# Phát hành Sumicar trên Google Play

Sumicar dùng package `com.nttng.dev.sumicar`, biến thể `mobileRelease`. Chạy từ thư mục gốc của repo.

## Phát hành bản mới

1. Đồng bộ `master` với `origin/master`. Kiểm tra các thay đổi sẽ đưa vào bản phát hành. Chỉnh `appVersionName` nếu cần và giữ `appVersionCode` ít nhất bằng mốc của các bản đã phát hành ngoài Play.
2. Chạy [kiểm tra môi trường](#kiểm-tra-môi-trường) bằng `./release.sh doctor`, sau đó chạy `./release.sh prepare`. Lệnh kiểm tra chứng thư upload, thử push Git ở chế độ dry run và chọn mã từ mốc lớn nhất trong catalog, các kênh, AAB và APK trên Play, cộng một. Sau khi build và kiểm tra AAB, lệnh ghi `appVersionCode` mới vào catalog và lưu AAB cùng file `.sha256` tại `fermata/build/outputs/play/`.
3. [Kiểm tra bản mobile](#kiểm-tra-bản-mobile) bằng đúng AAB vừa tạo. Nếu thay đổi giao diện xe, WebView hoặc hành vi dùng chung giữa hai flavor, làm thêm [kiểm thử Android Auto](docs/android-auto.md#kiểm-thử-android-auto).
4. Chạy `./release.sh internal <đường-dẫn-AAB>`. Lệnh kiểm tra chứng thư, package, phiên bản, các module và SHA-256 trước khi upload. Hoàn tất khi Play trả về bản `completed` đúng mã và đúng SHA-256. Nếu lần chạy trước đã phát hành chính AAB này, chạy lại sẽ xác minh bản trên kênh.
5. Commit mã nguồn và mã phiên bản đã phát hành, rồi push lên `master`. Dùng [link tham gia thử nghiệm](https://play.google.com/apps/testing/com.nttng.dev.sumicar) để cài hoặc cập nhật từ CH Play bằng tài khoản tester.

Ví dụ kiểm tra chữ ký và cấu trúc trước khi upload. Thay đường dẫn ví dụ bằng đường dẫn `prepare` vừa in. `verify` không chạy ứng dụng; hoàn tất bước 3 trước khi chạy `internal`.

```bash
aab=fermata/build/outputs/play/sumicar-2.0.3-273.aab
./release.sh verify "$aab"
./release.sh internal "$aab"
```

Dùng `./release.sh build` để build và kiểm tra tại chỗ với mã hiện tại trong catalog. Để đưa bản Internal testing đã kiểm tra sang Production, dùng chức năng promote trong Play Console. Nếu cần phát hành trực tiếp một AAB mới đã kiểm tra, dùng `./release.sh production "$aab"` sau khi `prepare`.

## Kiểm tra bản mobile

- Trên máy ảo điện thoại, dùng `bundletool build-apks` và `install-apks` với AAB chuẩn bị phát hành. Khi kiểm tra cập nhật, cài bản Internal testing trước với cùng khóa dùng để tạo APK kiểm thử, rồi cài đè bản mới. Kiểm tra mã phiên bản, ứng dụng lên foreground và crash log.
- Chạy `python3 scripts/emulator.py test --orientation both` trên máy ảo x86_64 theo [hướng dẫn kiểm thử](docs/web-fullscreen.md#chạy-kiểm-thử-trên-linux). Lệnh kiểm tra `mobileDebug`, không phải AAB release hay màn hình ô tô. Bài kiểm tra dùng trang WebView cục bộ để xác minh lịch sử và nút Quay lại. Workflow `Sumicar mobile checks` chạy bài kiểm tra và kiểm tra chế độ cài cùng app của module trong AAB `mobileRelease`.
- Mở các tính năng đã thay đổi trên AAB release. Ví dụ, mở YouTube và phát video trong WebView. Với FPT Play, mở tab và xác nhận trang thật tải được qua HTTPS. Địa chỉ chính thức là `https://fptplay.vn/`.
- Sau khi phát hành, xác nhận mã phiên bản rồi thử lại các tính năng trên lượt cài từ CH Play.

## Ghi nhận kết quả

Báo cáo riêng kết quả build, phát hành và kiểm thử. Ghi package, versionCode, kênh và trạng thái Play, thiết bị đã thử và kết quả từng tính năng. `completed` cùng SHA-256 xác nhận Play đã nhận đúng AAB, không xác nhận Android Auto đã mở được giao diện. Nếu chưa có DHU hoặc xe, ghi **chưa xác minh trên Android Auto** và chuyển danh sách kiểm thử cho tester Internal trước khi đề xuất lên Production.

## Kiểm tra môi trường

Chạy `./release.sh doctor` từ thư mục gốc. Lệnh kiểm tra JDK, Android SDK, NDK, CMake, dung lượng trống, bundletool, Bundler, chứng thư upload, thông tin xác thực và quyền truy cập dịch vụ. Lệnh trả mã khác 0 nếu có mục `FAIL`. Công cụ không build, tăng phiên bản hoặc upload.

- Git chạy `push --dry-run` tới `origin/master`. Với GitHub qua HTTPS, nếu Git chưa có credential helper, công cụ dùng phiên đăng nhập `gh` sẵn có trong phạm vi tiến trình. Khi push thủ công ở bước 5, có thể dùng `git -c 'credential.https://github.com.helper=!gh auth git-credential' push origin HEAD:master`.
- Google Play tạo một phiên chỉnh sửa tạm, đọc các kênh cùng danh sách AAB, APK rồi hủy phiên. Tránh chạy song song với phiên phát hành dùng cùng tài khoản dịch vụ. Quyền cập nhật từng kênh được Play kiểm tra khi phát hành.
- Hai mức kiểm tra dung lượng là 4 GiB cho thư mục dự án và 1 GiB cho thư mục tạm. Kiểm tra thêm hạn ngạch người dùng nếu máy báo hết dung lượng khi vẫn còn chỗ trống.

## Thiết lập máy Linux

- Cài Git, Bash, `flock`, Python 3, Ruby, Bundler, JDK 17, Android SDK Platform 36, Build Tools 36.0.0, NDK 29.0.14206865 và CMake 4.1.2. Đặt `ANDROID_HOME` nếu SDK ở ngoài `~/Android/Sdk`. Nếu chưa đặt `BUNDLETOOL_JAR`, [script chung với CI](scripts/bundletool.sh) tải bundletool vào cache người dùng và xác minh SHA-256 trước khi dùng. Để chạy các lệnh bundletool trực tiếp, dùng `java -jar "$(bash scripts/bundletool.sh)"` kèm tham số.
- Nếu đã đặt `SUMICAR_KEY_DIR`, công cụ dùng `upload.p12` và file `password` trong thư mục đó. Dùng thư mục riêng có quyền `0700`, file mật khẩu có quyền `0600`. Đổi alias mặc định `upload` bằng `SUMICAR_UPLOAD_KEY_ALIAS`.
- Khi không đặt thư mục riêng, công cụ ưu tiên `~/.config/sumicar/upload.p12` nếu có, với alias mặc định `sumicar-upload`. Cần `/usr/bin/python3`, `python3-dbus` và Linux Secret Service đã mở khóa. [Công cụ đọc mật khẩu](scripts/signing-password.py) tìm mục `dev.sumicar.Upload` theo đường dẫn khóa, ghi file tạm riêng tư và script xóa khi thoát. Nếu không có khóa tại đường dẫn này, công cụ dùng `~/.android/fermata-upload`.
- Nếu Play Console thay khóa upload, cập nhật fingerprint trong `fastlane/sumicar_release.rb` sau khi đối chiếu **App integrity → App signing → Upload key certificate**.
- Bật [Google Play Android Developer API](https://console.cloud.google.com/apis/library/androidpublisher.googleapis.com) và cấp cho service account quyền đọc ứng dụng, phát hành đúng kênh. Đặt JSON tại `~/.android/play-service-account.json` hoặc trỏ `SUPPLY_JSON_KEY` tới file. Cấu hình Git credential cho `origin` để bước dry run và push dùng cùng tài khoản.

## Xử lý lỗi

- **Upload keystore certificate SHA-256 does not match Play Console** — chọn khóa upload đã đăng ký và đúng alias. Fingerprint của khóa Play dùng để ký APK phân phối là mục riêng.
- **Version code already used** — kiểm tra trạng thái kênh trên Play, sau đó dùng lại đúng AAB và file SHA-256 nếu đã phát hành. Chạy `prepare` khi cần một mã mới.
- **403 / NOT_PUBLISHED** — kiểm tra quyền service account, trạng thái ứng dụng và nhóm tester trên kênh. Mời ít nhất một tài khoản tester rồi cài qua link tham gia thử nghiệm.
