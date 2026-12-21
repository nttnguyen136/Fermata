# Android Auto trên Sumicar

## Khi xe chỉ hiện Thư mục, Yêu thích và Danh sách phát

Trước tiên, xác định xe đang mở **danh mục media** hay **giao diện chiếu của ứng dụng**. Hai giao diện lấy danh sách mục từ hai nơi khác nhau.

- **Media:** `FermataMediaService.onLoadChildren()` gọi `DefaultMediaLib.getChildren()`. Ở thư mục gốc, ngoài nội dung phát gần nhất nếu có, ứng dụng trả về Thư mục, Yêu thích, Danh sách phát. YouTube và Browser là giao diện WebView, không phải thư mục media. Chỉ thấy các mục media này chưa đủ để kết luận thiếu module `web`.
- **Projection:** `CarService` cung cấp `MainCarActivity`. `NavBarMediator.getItems()` chọn các mục theo bố cục và addon đang hoạt động. Mở menu nổi trên xe để chọn YouTube, FPT Play, Trình duyệt, Toàn màn hình, Cài đặt hoặc Thoát. Cấu hình riêng cho từng thiết bị trong **Cài đặt → Menu nổi → Điện thoại / Ô tô**. Khai báo dịch vụ trong APK không đảm bảo Android Auto trên thiết bị sẽ cho phép mở giao diện này.

Khi mở mới giao diện chiếu hoặc bản Auto độc lập, SumiCar chọn YouTube nếu module này khả dụng. Ứng dụng vẫn ưu tiên khôi phục màn hình đang mở, xử lý yêu cầu mở nội dung cụ thể và tôn trọng lựa chọn addon khởi động trên xe. Bật **Thư mục** trong cấu hình menu nổi nếu cần.

Nếu chỉ có danh mục media, ghi lại cách mở ứng dụng từ màn hình xe và kiểm tra Android Auto có khởi chạy `CarService` không. Nếu giao diện chiếu đã mở nhưng thiếu tab, kiểm tra `AddonManager`, cấu hình thanh điều hướng và module `web`. Nếu có tab nhưng trang trống, kiểm tra WebView và kết nối mạng riêng.

## Chọn bản build

| Mục tiêu | Biến thể | Package mặc định |
| --- | --- | --- |
| Cập nhật Sumicar qua Play, kể cả thay đổi Android Auto | `mobileRelease` | `com.nttng.dev.sumicar` |
| Thử bản Auto độc lập | `autoRelease` | `com.nttng.dev.sumicar.auto` |

Từ bản 273, hai flavor dùng chung `fermata/src/main/AndroidManifest.xml`, `fermata/src/main/res/xml/automotive_app_desc.xml` và mã trong `fermata/src/main/java/me/aap/fermata/auto/` cho Projection. Manifest `fermata/src/auto/AndroidManifest.xml` còn yêu cầu phần cứng Automotive và khai báo các dịch vụ riêng như Mirror. Không dùng bản Auto độc lập để kết luận bản Play hoạt động trên điện thoại.

Khi sửa hành vi dùng chung, phân biệt:

- `BuildConfig.AUTO` hiện là `true` cho cả hai flavor. Cờ này không cho biết ứng dụng đang hiển thị trên xe.
- `BuildConfig.STANDALONE_AUTO` phân biệt bản Auto độc lập với bản mobile, ví dụ khi xử lý tự cập nhật ngoài Play.
- `MainActivityDelegate.isCarActivity()` xác định ngữ cảnh giao diện xe khi chạy; `usesPhoneNavigation()` xác định bố cục điện thoại.

Khi đổi các điều kiện này, kiểm tra cả hành vi WebView và phát nhạc/video trên điện thoại. Ví dụ, `YoutubeAddon` dùng `!AUTO` làm giá trị mặc định của `YT_PAUSE_ON_LEAVE`. Thử trên cả lượt cài mới và lượt cập nhật vì tùy chọn đã lưu có thể che khuất thay đổi mặc định.

## Kiểm thử Android Auto

Dùng điện thoại hỗ trợ Android Auto và [Desktop Head Unit (DHU) của Google](https://developer.android.com/training/cars/testing/dhu) hoặc xe đang đỗ. Máy ảo điện thoại chỉ chạy bài kiểm tra điều hướng không thay thế được bước này.

### Kết nối DHU qua ADB trên Linux

1. Trong Android Studio → SDK Manager → SDK Tools, cài **Android Auto Desktop Head Unit Emulator**. Trên điện thoại, bật USB debugging và chế độ nhà phát triển của Android Auto, sau đó chọn **Start head unit server** trong menu Android Auto.
2. Kết nối USB, chấp nhận yêu cầu gỡ lỗi và chọn đúng serial từ `adb devices`. Cài bản cần thử theo [hướng dẫn phát hành](../RELEASE.md#kiểm-tra-bản-mobile). Để xác minh bản phân phối, cài từ CH Play bằng tài khoản tester.
3. Chạy các lệnh sau, thay `SERIAL` bằng mã điện thoại:

```bash
export ANDROID_SERIAL=SERIAL
adb shell dumpsys package com.nttng.dev.sumicar | grep -E 'versionCode=|CarService'
adb forward tcp:5277 tcp:5277
cd "${ANDROID_HOME:-$HOME/Android/Sdk}/extras/google/auto"
./desktop-head-unit
```

4. Chấp nhận các bước thiết lập trên điện thoại. Sau khi thử, đóng DHU, chạy `adb forward --remove tcp:5277` trong cùng terminal và dừng head unit server trên điện thoại.

### Kết quả cần ghi lại

- **Trước khi kết nối:** xác nhận versionCode, nguồn cài và các phím tắt trong menu nổi trên điện thoại. Mở Web browser từ nút menu nổi. Thử nhập URL, Quay lại và rời YouTube khi đang phát.
- **Trên DHU hoặc xe đang đỗ:** ghi rõ Android Auto có liệt kê ứng dụng không, mở được danh mục media hay giao diện chiếu, khi mở mới có chọn sẵn YouTube không, có thể bật Thư mục trong cấu hình Ô tô và mở từ menu nổi không, có tải được YouTube, FPT Play và Web browser từ nút menu nổi không. Thử mục Toàn màn hình trong danh sách bên dưới các phím tắt khi đang phát video và dùng Quay lại để thoát. Nếu chỉ thấy media, ghi nhận Projection chưa mở được, không đánh dấu đạt dựa trên kết quả điện thoại.
- **Sau khi ngắt kết nối:** kiểm tra trạng thái phát, thử lại bàn phím, Quay lại và điều hướng điện thoại. Kết nối lại để kiểm tra khả năng mở lại giao diện xe.
- **Nếu lỗi:** ghi phiên bản Android, Android Auto, loại đầu xe hoặc DHU, thời điểm và bước tái hiện. Thu log trong lúc mở ứng dụng bằng `adb logcat -v time` và đối chiếu với `CarService`, `MainCarActivity`, `AndroidRuntime`. Chỉ chia sẻ đoạn liên quan sau khi loại bỏ thông tin cá nhân, URL riêng tư và token. Không có dòng log không đủ để kết luận dịch vụ không chạy.

### Kiểm tra YouTube giữa điện thoại và xe

Thử khi xe đang đỗ hoặc dùng DHU. Mở YouTube trong SumiCar trên cả hai màn hình.

1. Tắt tùy chọn tiếp tục video gần nhất. Phát video A trên điện thoại, chờ ít nhất 10 giây rồi mở YouTube trên xe. Xe phải phát tiếp A gần vị trí đang xem. Chỉ một màn hình phát âm thanh.
2. Chọn video B trên điện thoại khi xe đang mở YouTube. Kiểm tra xe chuyển sang B. Sau đó chọn C trên xe và kiểm tra điện thoại mở C ở trạng thái tạm dừng. Thử lại khi điện thoại vừa quay về từ một tab khác và khi xe đang tạm dừng.
3. Bấm Quay lại trên điện thoại khi xe phát C. Xe phải tiếp tục phát. Thử lại với tùy chọn tạm dừng khi rời YouTube được bật.
4. Trên xe, mở video ngang ở chế độ toàn màn hình của trình phát YouTube. Với chế độ giữ tỷ lệ, hình phải chạm ít nhất hai cạnh đối diện của vùng ứng dụng. Kiểm tra các nút Android và thoát toàn màn hình. Khung video trong trang phải trở lại kích thước cũ.
5. Trong trình phát YouTube toàn màn hình trên xe, vuốt một ngón xuống ít nhất 60dp từ vùng hình ảnh rồi thả tay. Video phải trở về trong trang, giữ vị trí và trạng thái phát hoặc tạm dừng. Thử cả khi ẩn và hiện điều khiển. Kiểm tra chạm đúp, kéo thanh tua, vuốt ngang, vuốt ngắn và thao tác hai ngón không kích hoạt cử chỉ thoát. Thử cuộn trang khi toàn màn hình từ menu nổi chỉ có video xem trước tắt tiếng. Đổi tác vụ vuốt trên xe và kiểm tra điện thoại vẫn dùng thao tác mặc định.
6. Khi xe đang đỗ, thử cả toàn màn hình trang và trình phát. Chạm nút ↻ để thoát, mở lại rồi giữ nút 2 giây để tạo lại WebView. Kiểm tra menu nổi, khả năng chạm, vị trí video YouTube và âm thanh sau khi phục hồi. Thử đổi góc, chỉnh độ đậm và tắt nút tại **Cài đặt → Toàn màn hình web**. Kiểm tra các nút của website ở góc còn lại vẫn nhận chạm.
7. Khi video YouTube đang phát toàn màn hình, chạm nhanh ↻, sau đó dùng nút toàn màn hình của chính YouTube để mở lại cùng video. Đợi các nút tự ẩn rồi chạm một lần vào vùng hình ảnh. Kiểm tra nút tạm dừng và thanh tua hiện lại, thử tạm dừng rồi phát tiếp. Lặp lại ba lần, gồm cả lúc mở lại ngay sau khi thoát. Kiểm tra video tiếp tục từ vị trí cũ và không tự thoát toàn màn hình.
8. Trên cả điện thoại và màn hình xe, thử YouTube, FPT Play và một video HTML có nút phát mặc định trong Trình duyệt. Khi video đang phát và bật tiếng, chọn **Toàn màn hình** từ menu nổi. Xác nhận chỉ có một bảng điều khiển, có nút tốc độ, phát hoặc tạm dừng, tua và thoát. Chạm ba lần liên tiếp ở nửa phải video có thể tua để tiến 20 giây, giữ để phát 2× rồi thả và kiểm tra tốc độ cũ. Trên luồng trực tiếp không cho tua, xác nhận hai nút tua bị vô hiệu hóa.
9. Rời ứng dụng rồi quay lại khi video đang toàn màn hình. Kiểm tra âm thanh chỉ phát một lần, nút Quay lại thoát được và khung hình trong trang được khôi phục. Ghi riêng trường hợp trang dùng khung toàn màn hình của WebView, chẳng hạn trình phát trong iframe khác nguồn.
