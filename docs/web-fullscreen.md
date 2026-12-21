# Toàn màn hình web của SumiCar

Trên điện thoại và Android Auto, [FermataChromeClient](../modules/web/src/main/java/me/aap/fermata/addon/web/FermataChromeClient.java) quản lý ba chế độ. Đối chiếu [quy tắc hiển thị và cử chỉ](design-system.md#toàn-màn-hình-và-phát-media) khi sửa giao diện.

| Chế độ | Điểm vào | Nơi nhận chạm | Thoát |
|---|---|---|---|
| Trang | `toggleFullScreen()` từ menu nổi | WebView vẫn cuộn được | Gỡ chế độ video của Activity |
| Video CSS | `requestVideo()` hoặc yêu cầu toàn màn hình của trang được JavaScript xử lý | [WebVideoControls](../modules/web/src/main/java/me/aap/fermata/addon/web/WebVideoControls.java) phủ trên WebView | Android gỡ bảng ngay và gửi lệnh khôi phục CSS đúng phiên |
| Khung riêng của WebView | `onShowCustomView()` | Khung do WebView cung cấp, WebView ban đầu được ẩn | Chờ `onHideCustomView()` hoặc hết thời gian chờ 1,5 giây |

## Lần theo một thao tác

1. [FermataWebView](../modules/web/src/main/java/me/aap/fermata/addon/web/FermataWebView.java) đăng ký kênh `SumicarVideoEvents`. [web_video.js](../modules/web/src/main/res/raw/web_video.js) được chèn khi tài liệu bắt đầu hoặc khi trang tải xong nếu WebView thiếu tính năng chèn sớm. Chỉ nhận sự kiện từ khung chính.
2. Từ menu, ứng dụng mở toàn màn hình trang rồi tìm video đang phát, bật tiếng và nằm trong vùng nhìn thấy. Nếu chỉ có video xem trước tắt tiếng, trang vẫn cuộn được. Yêu cầu từ trình phát có thể chọn trực tiếp phần tử video. Kiểm tra phần tử có thuộc tài liệu chính và CSS có phủ đủ màn hình. Video trong iframe hoặc nút gốc của trình duyệt có thể đi qua khung riêng.
3. Khi CSS áp dụng được, video giữ nguyên phần tử và nguồn phát. Mã phiên đi qua `videoChanged()`. WebView có thể trả số ở dạng số mũ. `videoRequest` loại bỏ phản hồi muộn sau khi đổi trang hoặc thoát. Chỉ phiên đang hoạt động được phép gỡ bảng.
4. Android xử lý chạm, vuốt, nhấn giữ và thanh tua. [YoutubeSwipes](../modules/web/src/main/java/me/aap/fermata/addon/web/yt/YoutubeSwipes.java) cung cấp cấu hình vuốt của YouTube trên xe. Lệnh phát, tua, tốc độ gửi qua `command()`. Bảng lấy trạng thái sau mỗi lệnh, sau đó thăm dò khi cần.
5. Kiểm tra cả Quay lại, nút thoát, chuyển tab, tạm dừng, quay lại ứng dụng và thay WebView. [WebRecovery](../modules/web/src/main/java/me/aap/fermata/addon/web/WebRecovery.java) quản lý nút cứu hộ và phục hồi trang. Khi JavaScript bận, Android vẫn có thể gỡ bảng. Trang phải đợi JavaScript chạy lại để khôi phục CSS. Khi luồng giao diện Android bị chặn, cả nút cứu hộ cũng phải đợi.

## Chạy kiểm thử trên Linux

Cần JDK 17, Python 3.10+, KVM, Android SDK và công cụ build theo [hướng dẫn phát hành](../RELEASE.md#thiết-lập-máy-linux). Đặt `ANDROID_HOME` nếu SDK nằm ngoài `~/Android/Sdk`. Cài ảnh máy ảo một lần nếu thiếu.

```bash
sdkmanager 'platform-tools' 'emulator' 'system-images;android-35;google_apis;x86_64'
python3 scripts/emulator.py start
python3 scripts/emulator.py test --orientation both
python3 scripts/emulator.py stop
```

- `start` kiểm tra dung lượng, chọn cặp cổng trống, tạo máy ảo riêng dưới thư mục cache của người dùng và chờ Android khởi động, mở khóa, sẵn sàng cài APK. Có thể chọn ảnh đã cài với `--image 'system-images;android-36;google_apis_playstore;x86_64'` khi tạo máy mới. Xem `emulator.log` trong `${XDG_CACHE_HOME:-$HOME/.cache}/sumicar/avds/` nếu khởi động lỗi.
- `test` nhận `--orientation portrait`, `landscape`, `both` hoặc `current`. Dùng `--serial emulator-5554` để chọn máy ảo đang chạy. Công cụ xác nhận hướng hiển thị thực tế và khôi phục cài đặt xoay khi kết thúc. `stop` chỉ dừng và xóa AVD riêng. Dữ liệu trong AVD đó sẽ mất.
- [CI](../.github/workflows/mobile-checks.yml) chạy cùng lệnh kiểm thử trên AVD của runner. [Trình kiểm tra JUnit](../scripts/test-phone-navigation.py) đối chiếu mọi phương thức `@Test` của [PhoneNavigationTest](../fermata/src/androidTestMobile/java/me/aap/fermata/ui/PhoneNavigationTest.java) với XML mới đúng thiết bị. Thiếu, trùng, bỏ qua hoặc lỗi đều khiến lượt chạy thất bại.
- Dùng `python3 -m unittest discover -s scripts/tests` để kiểm tra công cụ trên máy phát triển. Xem [kiểm thử Projection](android-auto.md#kiểm-thử-android-auto) cho điện thoại kết nối DHU hoặc xe.

## Đọc kết quả

Mở `build/phone-tests/<hướng>/` hoặc tải artifact `sumicar-mobile-test-results` trong CI. Mỗi lượt lưu XML, `logcat.txt` và `video.json`. Khi kiểm thử thất bại, `failure.png` ghi lại màn hình lúc trình chạy phát hiện lỗi. Activity có thể đã đóng. Kiểm tra thông tin cá nhân trước khi chia sẻ.

Theo dõi trực tiếp bản debug bằng `adb -s SERIAL logcat -s SumicarVideo:I WebRecovery:W`. [VideoDiagnostics](../modules/web/src/main/java/me/aap/fermata/addon/web/VideoDiagnostics.java) chỉ ghi tên sự kiện và thời gian. Báo cáo thống kê số mẫu, trung vị, phân vị 95 và tối đa theo mili giây.

| Trường | Cách đọc |
|---|---|
| `latency_ms.panel` | Từ sự kiện nhấc tay đến ngay trước lần vẽ bảng kế tiếp. Thời gian hiển thị vật lý và truyền hình ảnh sang đầu xe nằm ngoài phép đo. |
| `latency_ms.js_toggle`, `js_seek`, `js_skip` | Thời gian từ lúc gửi lệnh đến callback JavaScript. Thời gian tải mạng và giải mã khung hình sau tua có thể dài hơn. |
| `events.renderer_stall` | Số đợt trình dựng trang báo mất phản hồi. Bộ kiểm thử chủ động tạo tình huống này. |
| `events.custom_view` | Số lần nhận khung riêng, gồm cả các bài kiểm thử đường dự phòng. |
| `events.css_open`, `events.css_close` | Số lần tạo và gỡ bảng CSS trên toàn bộ lượt chạy. |
| `cycles_completed` | Ca kiểm thử lặp lại phải hoàn thành 50 lần liên tiếp. Mỗi lần xác nhận bảng nhận chạm, thoát được, WebView giữ nguyên và video tiếp tục phát trong trang. |

So sánh cùng thiết bị, hướng màn hình và phiên bản WebView. Giữ riêng kết quả của điện thoại, màn hình xe và máy ảo. Nếu bảng phản hồi chậm, xem `panel` và cảnh báo `WebRecovery`. Nếu bảng phản hồi nhanh nhưng lệnh phát chậm, xem độ trễ JavaScript và tình trạng trình dựng trang.
