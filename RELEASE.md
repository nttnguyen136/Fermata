# Phát hành Sumicar trên Google Play

Sumicar dùng package `com.nttng.dev.sumicar`, biến thể `mobileRelease`. Chạy từ thư mục gốc của repo.

## Phát hành bản mới

1. Đồng bộ `master` với `origin/master`. Kiểm tra các thay đổi sẽ đưa vào bản phát hành. Chỉnh `appVersionName` nếu cần và giữ `appVersionCode` ít nhất bằng mốc của các bản đã phát hành ngoài Play.
2. Chạy [kiểm tra môi trường](#kiểm-tra-môi-trường) bằng `./release.sh doctor`, sau đó chạy `./release.sh prepare`. Lệnh kiểm tra chứng thư upload, thử push Git ở chế độ dry run và chọn mã từ mốc lớn nhất trong catalog, các kênh, AAB và APK trên Play, cộng một. Sau khi build và kiểm tra AAB, lệnh ghi `appVersionCode` mới vào catalog và lưu AAB cùng file `.sha256` và `.build.json` tại `fermata/build/outputs/play/`.
3. Chạy `./release.sh test <đường-dẫn-AAB>` với đúng file vừa tạo, sau đó [kiểm tra tính năng thay đổi](#kiểm-tra-bản-mobile). Nếu thay đổi giao diện xe, WebView hoặc hành vi dùng chung giữa hai flavor, làm thêm [kiểm thử Android Auto](docs/android-auto.md#kiểm-thử-android-auto).
4. Chạy `./release.sh internal <đường-dẫn-AAB>`. Lệnh kiểm tra chứng thư, package, phiên bản, các module và SHA-256 trước khi upload. Hoàn tất khi Play trả về bản `completed` đúng mã và đúng SHA-256. Nếu lần chạy trước đã phát hành chính AAB này, chạy lại sẽ xác minh bản trên kênh.
5. Commit mã nguồn và mã phiên bản đã phát hành, rồi push lên `master`. Dùng [link tham gia thử nghiệm](https://play.google.com/apps/testing/com.nttng.dev.sumicar) để cài hoặc cập nhật từ CH Play bằng tài khoản tester.

Thay đường dẫn ví dụ bằng đường dẫn `prepare` vừa in. Dùng `verify` khi chỉ cần kiểm tra chữ ký và cấu trúc. Lệnh `test` đã bao gồm bước này.

```bash
aab=fermata/build/outputs/play/sumicar-2.0.4-297.aab
./release.sh test "$aab"
./release.sh internal "$aab"
```

Dùng `./release.sh build` để build và kiểm tra tại chỗ với mã hiện tại trong catalog. Dùng AAB tại `fermata/build/outputs/local/` để thử lệnh `test` mà vẫn giữ nguyên bản trong `play/`. Để đưa bản Internal testing đã kiểm tra sang Production, dùng chức năng promote trong Play Console. Nếu cần phát hành trực tiếp một AAB mới đã kiểm tra, dùng `./release.sh production "$aab"` sau khi `prepare` và `test`.

## Kiểm tra bản mobile

Lệnh `./release.sh test "$aab"` cần [ảnh máy ảo API 35 x86_64 và KVM](docs/web-fullscreen.md#chạy-kiểm-thử-trên-linux). Công cụ tạo máy ảo riêng rồi xóa khi hoàn tất. Không chạy song song với phiên Gradle kiểm thử cùng dự án.

Đầu tiên, công cụ chạy unit test của `mobileDebug` và `autoDebug`, gồm các ca [YouTube trên màn hình xe](fermata/src/testMobile/java/me/aap/fermata/addon/web/yt/YoutubePlaybackTest.java) trong ứng dụng mobile. Nếu có lỗi, công cụ dừng trước khi tạo máy ảo và không cấp kết quả đạt cho AAB.

Nếu ổ chứa dự án thiếu chỗ, đặt `SUMICAR_TEST_TMPDIR` trỏ tới thư mục trên ổ còn đủ dung lượng cho cả `doctor` và `test`. Báo cáo vẫn nằm trong dự án. Ví dụ, chạy `export SUMICAR_TEST_TMPDIR=/tmp` nếu ổ đó còn ít nhất 8 GiB và có đủ RAM khi dùng tmpfs.

1. [Fastlane](fastlane/sumicar_release.rb) chọn AAB có mã cao nhất thấp hơn bản mới kèm `.sha256` trong `fermata/build/outputs/play/`. Nếu máy chưa có bản cũ hoặc cần thử từ một bản cụ thể, đặt `SUMICAR_PREVIOUS_AAB` trỏ tới file `sumicar-<tên>-<mã>.aab` và đặt `.sha256` bên cạnh. Kiểm tra mã cũ trong báo cáo vì thư mục này có thể chứa cả bản đã chuẩn bị nhưng chưa phát hành.
2. [Kiểm thử cập nhật](scripts/release_smoke.py) dùng bundletool tạo APK từ hai AAB với cùng khóa debug. Công cụ cài bản cũ, mở, cài đè bản mới, kiểm tra thời điểm cài ban đầu, mã phiên bản, ứng dụng ở foreground và crash log. Trên bản mới, công cụ mở [trang cục bộ](scripts/fixtures/playback.html) qua ADB reverse rồi thử toàn màn hình, chuyển video, tua hai hướng, phát, tạm dừng và thoát.
3. [Trình kiểm tra phát hành](scripts/release_checks.py) chạy toàn bộ `mobileDebug` dọc và ngang, sau đó `autoDebug` ngang. Mỗi lượt có thư mục riêng trong `build/release-tests/<mã>/` gồm `results.json`, ảnh, crash log và [báo cáo instrumentation](docs/web-fullscreen.md#đọc-kết-quả).

Trước khi upload mới lên Internal hoặc Production, Fastlane đối chiếu `.build.json` và `.tested.json` với mã phiên bản, SHA-256 của AAB và nội dung mã nguồn, gồm cả thay đổi chưa commit. Lượt `test` mới xóa kết quả đạt cũ và chỉ ghi lại sau khi mọi bước đều qua. Nếu kiểm thử lỗi, xem báo cáo và chạy lại toàn bộ lệnh `test`. Chạy riêng một ca chỉ phục vụ chẩn đoán. Nếu đổi mã nguồn, bộ kiểm thử hoặc AAB, chạy lại `prepare` và `test`. Có thể xác minh lại AAB đã phát hành trên đúng kênh mà không upload lại.

### Kiểm tra trên dịch vụ thật

- Mở các tính năng đã thay đổi trên AAB release. Ví dụ, mở YouTube và phát video trong WebView. Với FPT Play, mở tab và xác nhận trang thật tải được qua HTTPS. Địa chỉ chính thức là `https://fptplay.vn/`.
- Sau khi phát hành, xác nhận mã phiên bản rồi thử lại các tính năng trên lượt cài từ CH Play.

## Ghi nhận kết quả

Báo cáo riêng kết quả build, phát hành và kiểm thử. Ghi package, versionCode, kênh và trạng thái Play, thiết bị đã thử và kết quả từng tính năng. `completed` cùng SHA-256 xác nhận Play đã nhận đúng AAB, không xác nhận Android Auto đã mở được giao diện. Nếu chưa có DHU hoặc xe, ghi **chưa xác minh trên Android Auto** và chuyển danh sách kiểm thử cho tester Internal trước khi đề xuất lên Production.

## Kiểm tra môi trường

Chạy `./release.sh doctor` từ thư mục gốc. Lệnh kiểm tra JDK, Android SDK, NDK, CMake, dung lượng trống, bundletool, Bundler, chứng thư upload, thông tin xác thực và quyền truy cập dịch vụ. Lệnh trả mã khác 0 nếu có mục `FAIL`. Công cụ không build, tăng phiên bản hoặc upload.

- Git chạy `push --dry-run` tới `origin/master`. Với GitHub qua HTTPS, nếu Git chưa có credential helper, công cụ dùng phiên đăng nhập `gh` sẵn có trong phạm vi tiến trình. Khi push thủ công ở bước 5, có thể dùng `git -c 'credential.https://github.com.helper=!gh auth git-credential' push origin HEAD:master`.
- Google Play tạo một phiên chỉnh sửa tạm, đọc các kênh cùng danh sách AAB, APK rồi hủy phiên. Tránh chạy song song với phiên phát hành dùng cùng tài khoản dịch vụ. Quyền cập nhật từng kênh được Play kiểm tra khi phát hành.
- Công cụ kiểm tra quyền đọc và ghi `/dev/kvm`, tăng tốc máy ảo, ảnh API 35 và dung lượng trống. Cần 4 GiB cho dự án, 1 GiB cho thư mục tạm và 8 GiB trên ổ tạo AVD. Mặc định AVD nằm dưới `build/`. Kiểm tra thêm hạn ngạch người dùng nếu máy báo hết dung lượng khi vẫn còn chỗ trống.
- Công cụ chọn AAB cũ theo mã dự kiến của lần `prepare` kế tiếp rồi kiểm tra checksum, chữ ký, package, mã phiên bản và module. Nếu Play không truy cập được, công cụ báo lỗi và vẫn kiểm tra AAB theo mốc catalog.

## Thiết lập máy Linux

- Cài Git, Bash, `flock`, Python 3, Ruby, Bundler, JDK 17, Android SDK Platform 36, Build Tools 36.0.0, NDK 29.0.14206865 và CMake 4.1.2. Đặt `ANDROID_HOME` nếu SDK ở ngoài `~/Android/Sdk`. Nếu chưa đặt `BUNDLETOOL_JAR`, [script chung với CI](scripts/bundletool.sh) tải bundletool vào cache người dùng và xác minh SHA-256 trước khi dùng. Để chạy các lệnh bundletool trực tiếp, dùng `java -jar "$(bash scripts/bundletool.sh)"` kèm tham số.
- Nếu đã đặt `SUMICAR_KEY_DIR`, công cụ dùng `upload.p12` và file `password` trong thư mục đó. Dùng thư mục riêng có quyền `0700`, file mật khẩu có quyền `0600`. Đổi alias mặc định `upload` bằng `SUMICAR_UPLOAD_KEY_ALIAS`.
- Khi không đặt thư mục riêng, công cụ ưu tiên `~/.config/sumicar/upload.p12` nếu có, với alias mặc định `sumicar-upload`. Cần `/usr/bin/python3`, `python3-dbus` và Linux Secret Service đã mở khóa. [Công cụ đọc mật khẩu](scripts/signing-password.py) tìm mục `dev.sumicar.Upload` theo đường dẫn khóa, ghi file tạm riêng tư và script xóa khi thoát. Nếu không có khóa tại đường dẫn này, công cụ dùng `~/.android/fermata-upload`.
- Nếu Play Console thay khóa upload, cập nhật fingerprint trong `fastlane/sumicar_release.rb` sau khi đối chiếu **App integrity → App signing → Upload key certificate**.
- Bật [Google Play Android Developer API](https://console.cloud.google.com/apis/library/androidpublisher.googleapis.com) và cấp cho service account quyền đọc ứng dụng, phát hành đúng kênh. Đặt JSON tại `~/.android/play-service-account.json` hoặc trỏ `SUPPLY_JSON_KEY` tới file. Cấu hình Git credential cho `origin` để bước dry run và push dùng cùng tài khoản.

### Chạy khi không có phiên đăng nhập đồ họa

Với khóa mặc định, thứ tự ưu tiên là `SUMICAR_UPLOAD_PASSWORD_FILE`, tệp mã hóa `~/.config/sumicar/upload.cred` rồi GNOME Keyring. Tệp mã hóa dùng `systemd-creds encrypt --user --with-key=host --name=sumicar-upload` với mật khẩu ký làm đầu vào và quyền tệp `0600`. Lệnh phát hành giải mã vào thư mục tạm riêng và xóa khi thoát. Tài khoản đã tạo tệp có thể tự giải mã trên máy đó mà không cần đăng nhập đồ họa. Khi đổi mật khẩu ký, cần tạo lại tệp hoặc gỡ tệp để quay về Keyring. Nếu giải mã thất bại, quy trình dừng.

- Cho tài khoản chạy kiểm thử quyền dùng KVM qua nhóm `kvm` hoặc cấp nhóm bổ sung cho riêng tiến trình chạy AVD. Kiểm tra quyền trong chính phiên chạy kiểm thử. Tránh mở quyền ghi `/dev/kvm` cho mọi người dùng.
- Với khóa `~/.config/sumicar/upload.p12`, đặt `SUMICAR_UPLOAD_PASSWORD_FILE` trỏ đến file do trình quản lý bí mật cấp riêng cho tiến trình ký. Dùng file thường thuộc tài khoản chạy lệnh, quyền `0400` hoặc `0600`, ngoài repo. Không đặt đồng thời `SUMICAR_KEY_DIR`. Công cụ bỏ qua Secret Service, tạo bản sao riêng tư và xóa bản sao khi thoát. Trình quản lý bí mật chịu trách nhiệm thu hồi file nguồn.
- Ví dụ khi dịch vụ systemd đã nạp credential `sumicar-upload`, chạy `export SUMICAR_UPLOAD_PASSWORD_FILE="$CREDENTIALS_DIRECTORY/sumicar-upload"` trong phiên dịch vụ. Chạy `./release.sh doctor` trước `prepare`. Không truyền giá trị mật khẩu qua dòng lệnh hoặc ghi vào nhật ký. Chỉ cấp thông tin ký cho các bước cần ký và kiểm tra khóa.

## Kiểm tra trên GitHub

CI trên mỗi push và pull request chạy unit test và Android Lint cho cả hai biến thể Debug. [Mốc Lint](fermata/lint-baseline.xml) ghi nhận các lỗi đã có trước khi bật kiểm tra. Lỗi mới làm CI thất bại. Khi sửa lỗi cũ, xóa mục tương ứng khỏi mốc.

## Xử lý lỗi

- **Upload keystore certificate SHA-256 does not match Play Console** — chọn khóa upload đã đăng ký và đúng alias. Fingerprint của khóa Play dùng để ký APK phân phối là mục riêng.
- **Version code already used** — kiểm tra trạng thái kênh trên Play, sau đó dùng lại đúng AAB và file SHA-256 nếu đã phát hành. Chạy `prepare` khi cần một mã mới.
- **403 / NOT_PUBLISHED** — kiểm tra quyền service account, trạng thái ứng dụng và nhóm tester trên kênh. Mời ít nhất một tài khoản tester rồi cài qua link tham gia thử nghiệm.
