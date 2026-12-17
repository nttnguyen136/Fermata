# Phát hành Sumicar trên Google Play

Ứng dụng dùng package `com.nttng.dev.sumicar`, biến thể `mobileRelease`. Chạy các lệnh từ thư mục gốc của repo. Dùng `./release.sh` để Gradle ký bằng khóa upload riêng. Nếu gọi Gradle trực tiếp mà thiếu cấu hình ký, dự án có thể dùng khóa mặc định tạo từ mã nguồn.

## Những lần phát hành tiếp theo

1. Đồng bộ nhánh `master` từ repo `nttnguyen136/Fermata`. Kiểm tra `git status` và các thay đổi sẽ đưa vào bản phát hành.
2. Mở [gradle/libs.versions.toml](gradle/libs.versions.toml). Đổi `appVersionName` nếu cần. Đảm bảo `appVersionCode` ít nhất bằng mã lớn nhất đã dùng trên mọi kênh, kể cả bản tải thủ công.
3. Chạy `./release.sh build` để kiểm tra build và chữ ký. Lệnh giữ nguyên mã phiên bản và chỉ tạo file tại `fermata/build/outputs/play/sumicar-<versionName>-<versionCode>.aab`.
4. Khi muốn gửi cho nhóm thử nghiệm, chạy `./release.sh internal`. Kiểm tra mã phiên bản trong Play Console và cài bản thử nghiệm từ Google Play.
5. Để phát hành đúng bản đã thử nghiệm, dùng chức năng chuyển bản phát hành sang Production trong Play Console. Nếu muốn **build mới và gửi thẳng lên Production**, chạy `./release.sh production`. Lệnh này dùng trạng thái `completed`, không hỏi lại và không tạo bản nháp.
6. Kiểm tra trạng thái trên Play Console. Xem `git diff -- gradle/libs.versions.toml`, commit mã phiên bản mới và đẩy lên repo Sumicar để máy khác dùng cùng mốc.

Hai lệnh upload lấy số lớn hơn giữa mã trong repo và mã cao nhất của **kênh đích**, rồi cộng một. Fastlane ghi mã mới sau khi ký, trước khi upload. Nếu mất mạng hoặc upload lỗi, kiểm tra Play Console trước khi thử lại. Chạy lại sẽ cấp mã mới. Fastlane bỏ qua mô tả, ảnh và ghi chú phát hành.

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
- **Ứng dụng còn ở trạng thái draft** — hoàn thành thiết lập và bản phát hành đầu tiên trên Play Console trước khi dùng quy trình upload tự động.
