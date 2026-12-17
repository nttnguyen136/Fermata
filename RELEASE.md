# Phát hành Sumicar trên Google Play

Ứng dụng dùng package `com.nttng.dev.sumicar`, biến thể `mobileRelease`. Chạy các lệnh từ thư mục gốc của repo. Dùng `./release.sh` để Gradle ký bằng khóa upload riêng. Nếu gọi Gradle trực tiếp mà thiếu cấu hình ký, dự án có thể dùng khóa mặc định tạo từ mã nguồn.

## Những lần phát hành tiếp theo

1. Đồng bộ nhánh `master` từ repo `nttnguyen136/Fermata`. Kiểm tra `git status` và các thay đổi sẽ đưa vào bản phát hành.
2. Mở [gradle/libs.versions.toml](gradle/libs.versions.toml). Đổi `appVersionName` nếu cần. Đảm bảo `appVersionCode` ít nhất bằng mã lớn nhất đã dùng trên mọi kênh, kể cả bản tải thủ công.
3. [Đối chiếu khóa upload](#đối-chiếu-khóa-upload), rồi chạy `./release.sh build`. Lệnh dùng mã phiên bản hiện tại và tạo AAB tại `fermata/build/outputs/play/sumicar-<versionName>-<versionCode>.aab`.
4. [Kiểm tra AAB trên cấu hình điện thoại](#kiểm-tra-bản-mobile). Để đưa đúng AAB vừa kiểm tra lên kênh thử nghiệm, làm theo mục [Phát hành AAB đã kiểm tra](#phát-hành-aab-đã-kiểm-tra). Lệnh `./release.sh internal` cấp mã phiên bản mới và build lại trước khi tải lên.
5. Để phát hành đúng bản đã thử nghiệm, chuyển bản phát hành sang Production trong Play Console. Lệnh `./release.sh production` dành cho trường hợp đã quyết định build mới và phát hành ngay lên Production với trạng thái `completed`.
6. Kiểm tra trạng thái trên Play Console. Xem `git diff -- gradle/libs.versions.toml`, commit mã phiên bản mới và đẩy lên repo Sumicar để máy khác dùng cùng mốc.

Hai lệnh upload lấy số lớn hơn giữa mã trong repo và mã cao nhất của **kênh đích**, rồi cộng một. Fastlane ghi mã mới sau khi ký, trước khi upload. Nếu mất mạng hoặc upload lỗi, kiểm tra Play Console trước khi thử lại. Chạy lại sẽ cấp mã mới. Fastlane bỏ qua mô tả, ảnh và ghi chú phát hành.

## Đối chiếu khóa upload

Trong Play Console, mở **App integrity → App signing → Upload key certificate**. Lấy SHA-256 của chứng thư upload để đối chiếu với khóa sẽ dùng. Chứng thư ký APK mà Google Play phân phối có mục riêng.

Với cấu hình chuẩn của `release.sh`, chạy trong Bash:

```bash
signing_dir="${SUMICAR_KEY_DIR:-$HOME/.android/fermata-upload}"
keytool -list -v -alias upload \
  -keystore "$signing_dir/upload.p12" -storepass:file "$signing_dir/password"
```

Chỉ dùng kho khóa có SHA-256 trùng với chứng thư upload. Trên máy Linux đã dùng để phát hành bản 271, khóa đăng ký nằm ở `~/.config/sumicar/upload.p12`, alias `sumicar-upload`, mật khẩu lưu trong Linux Secret Service. Khi dùng kho này, cấu hình ký phải lấy mật khẩu từ keyring và chọn đúng alias. `SUMICAR_KEY_DIR` chỉ đổi thư mục, còn [fastlane/sign.gradle](fastlane/sign.gradle) dùng alias `upload`.

Sau khi build, chạy `jarsigner -verify "$aab"` để xác minh chữ ký và `keytool -printcert -jarfile "$aab"` để đối chiếu lại SHA-256 của signer với Play Console.

## Kiểm tra bản mobile

1. Đọc manifest của AAB bằng `bundletool dump manifest --bundle="$aab"`. Xác nhận package `com.nttng.dev.sumicar` và `versionCode` dự kiến.
2. Dùng `bundletool build-apks` và `install-apks` để kiểm tra các APK tách trên máy ảo điện thoại. Nếu bản phát hành dùng để cập nhật, cài đè lên bản đang ở kênh thử nghiệm. Xác nhận lại mã phiên bản sau khi cài, mở app, kiểm tra màn hình chính giữ foreground và đọc crash log.
3. Với thay đổi liên quan đến mô-đun, mở tính năng sau khi cài. Ví dụ, mở YouTube và phát một MP4 mẫu bằng VLC. Với mô-đun cài sẵn, kiểm tra tính năng hoạt động mà không tải thêm. Các mô-đun cài sẵn có thể được gộp vào APK `base`.
4. Sau khi tải lên kênh **Thử nghiệm nội bộ**, dùng tài khoản tester cài hoặc cập nhật qua CH Play, xác nhận mã phiên bản rồi thử lại các tính năng. Với mô-đun tải theo yêu cầu, bật tiện ích và xác nhận nó tải thành công trên bản cài qua CH Play. `bundletool --local-testing` kiểm tra tải mô-đun từ file cục bộ.

Khi tiếp nhận lỗi cài mô-đun, ghi lại mã phiên bản, nguồn cài, tên mô-đun và mã lỗi Play nếu lấy được. Nếu `bundletool validate` in quá nhiều thông tin, chuyển output sang file và đọc phần cần thiết khi kiểm tra.

## Phát hành AAB đã kiểm tra

1. Trước khi build AAB sẽ tải lên, chọn `appVersionCode` lớn hơn mã đã dùng trên Play. Dùng `./release.sh build` với mã đó, kiểm tra gói theo các bước trên và lưu SHA-256 của file bằng `sha256sum "$aab"`.
2. Mở **Testing → Internal testing** trong Play Console, tạo bản phát hành và chọn đúng AAB đã kiểm tra. Nếu tải qua API, dùng Fastlane với đường dẫn đến file đó và kênh `internal`. Ví dụ dưới đây chạy trong Bash sau khi đã cài dependencies theo [Gemfile.lock](Gemfile.lock). Đặt `aab` thành đường dẫn tuyệt đối của file đã kiểm tra trước khi chạy.

```bash
: "${aab:?Đặt aab thành đường dẫn tuyệt đối tới AAB đã kiểm tra}"
export PATH="$HOME/.local/share/sumicar/ruby/bin:$PATH"
export BUNDLE_PATH="$PWD/vendor/bundle" FASTLANE_SKIP_UPDATE_CHECK=1 FASTLANE_OPT_OUT=1
export SUPPLY_JSON_KEY="${SUPPLY_JSON_KEY:-$HOME/.android/play-service-account.json}"

flock -n .gradle/sumicar-release.lock \
  bundle exec fastlane run upload_to_play_store \
    package_name:com.nttng.dev.sumicar "aab:$aab" \
    track:internal release_status:completed skip_upload_apk:true \
    skip_upload_metadata:true skip_upload_images:true \
    skip_upload_screenshots:true skip_upload_changelogs:true
```

3. Kiểm tra kênh **Thử nghiệm nội bộ** có đúng `versionCode`. Nếu xác minh qua API, đối chiếu SHA-256 từ `edits.bundles.list` với file đã thử. Dùng [link tham gia thử nghiệm](https://play.google.com/apps/testing/com.nttng.dev.sumicar) để cài qua CH Play.

## Thiết lập máy Linux mới

- Cài Git, Bash, `flock`, JDK 17, Android SDK Platform 36, Build Tools 36.0.0, NDK 29.0.14206865 và CMake 4.1.2. Đặt `ANDROID_HOME` nếu SDK ở ngoài `~/Android/Sdk`. Script thêm thư mục chứa Ninja của CMake vào PATH.
- Cài Ruby và Bundler. Cấu hình đã chạy với Ruby 3.3.14 và Bundler 2.5.22. Script ưu tiên `~/.local/share/sumicar/ruby/bin`, sau đó dùng PATH và tự cài gem theo [Gemfile.lock](Gemfile.lock).
- Khôi phục khóa upload đã đăng ký từ bản sao lưu an toàn. Đặt `upload.p12` (alias `upload`) và file văn bản `password` trong `~/.android/fermata-upload/`. Có thể đổi thư mục bằng `SUMICAR_KEY_DIR`.
- Để upload, bật [Google Play Android Developer API](https://console.cloud.google.com/apis/library/androidpublisher.googleapis.com), tạo [Service Account](https://console.cloud.google.com/iam-admin/serviceaccounts) và mời email của tài khoản trong Play Console → Users and permissions. Chỉ cấp quyền cho Sumicar, gồm xem thông tin ứng dụng và phát hành lên kênh thử nghiệm. Cấp thêm quyền Production nếu cần.
- Lưu khóa JSON của tài khoản tại `~/.android/play-service-account.json` hoặc đặt `SUPPLY_JSON_KEY` trỏ tới file. Không đưa khóa, mật khẩu hoặc JSON vào Git, log hay tin nhắn.

```bash
chmod 700 ~/.android/fermata-upload
chmod 600 ~/.android/fermata-upload/{upload.p12,password}
chmod 600 ~/.android/play-service-account.json
./release.sh build
```

## Xử lý lỗi

- **Missing signing file** — kiểm tra thư mục khóa, tên file và quyền đọc. Không tạo khóa mới cho bản cập nhật.
- **Missing Google Play service account** — kiểm tra đường dẫn JSON. Chế độ `build` không cần JSON.
- **403** — kiểm tra API đã bật đúng project và email Service Account có quyền trên đúng ứng dụng và kênh. Quyền đọc không đảm bảo quyền phát hành.
- **Version code already used** — đối chiếu mã lớn nhất trong Play Console với `appVersionCode`, cập nhật mốc cục bộ rồi chạy lại lệnh upload.
- **Wrong upload key** — so sánh SHA-256 của chứng thư ký AAB với mục **Upload key certificate**. Dùng khóa đã đăng ký để ký AAB cần phát hành.
- **Internal App Sharing báo `NOT_PUBLISHED`** — kiểm tra trạng thái phát hành và kênh **Thử nghiệm nội bộ** trong Play Console. Nếu kênh đã hoạt động, xác nhận nhóm tester trước khi tải AAB lên kênh đó.
- **Ứng dụng còn ở trạng thái draft** — hoàn thành thiết lập và bản phát hành đầu tiên trên Play Console trước khi dùng quy trình upload tự động.
