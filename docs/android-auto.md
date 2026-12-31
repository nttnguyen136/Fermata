# Android Auto trên Sumicar

## Khi xe chỉ hiện Thư mục, Yêu thích và Danh sách phát

Trước tiên, xác định xe đang mở **danh mục media** hay **giao diện chiếu của ứng dụng**. Hai giao diện lấy danh sách mục từ hai nơi khác nhau.

- **Media:** `FermataMediaService.onLoadChildren()` gọi `DefaultMediaLib.getChildren()`. Ở thư mục gốc, ngoài nội dung phát gần nhất nếu có, ứng dụng trả về Thư mục, Yêu thích, Danh sách phát. YouTube và Browser là giao diện WebView, không phải thư mục media. Chỉ thấy các mục media này chưa đủ để kết luận thiếu module `web`.
- **Projection:** `CarService` cung cấp `MainCarActivity`. `NavBarMediator.getItems()` chọn các mục theo bố cục và addon đang hoạt động. Mở menu nổi trên xe để chọn YouTube, FPT Play, TikTok, Trình duyệt, Toàn màn hình, Cài đặt hoặc Thoát. Cấu hình riêng cho từng thiết bị trong **Cài đặt → Menu nổi → Điện thoại / Ô tô**. Khai báo dịch vụ trong APK không đảm bảo Android Auto trên thiết bị sẽ cho phép mở giao diện này.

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
- `BuildConfig.STANDALONE_AUTO` phân biệt bản Auto độc lập với bản mobile. Bản Auto độc lập dùng package riêng và không tự kiểm tra cập nhật.
- `MainActivityDelegate.isCarActivity()` xác định ngữ cảnh giao diện xe khi chạy; `usesPhoneNavigation()` xác định bố cục điện thoại.

Trên điện thoại, **Cài đặt → Khác → Kiểm tra bản cập nhật trên Google Play khi mở ứng dụng** mặc định bật. Khi ứng dụng trở lại màn hình, [PlayUpdates](../fermata/src/main/java/me/aap/fermata/ui/activity/PlayUpdates.java) hỏi Google Play về bản cập nhật của gói đang chạy. Ứng dụng chỉ mời cập nhật tối đa một lần trong 24 giờ và có thể tiếp tục lượt cập nhật đã chấp nhận. Khi kiểm thử trên xe, kiểm tra lời mời trên điện thoại.

Khi đổi các điều kiện này, kiểm tra cả hành vi WebView và phát nhạc/video trên điện thoại. Ví dụ, `YoutubeAddon` dùng `!AUTO` làm giá trị mặc định của `YT_PAUSE_ON_LEAVE`. Thử trên cả lượt cài mới và lượt cập nhật vì tùy chọn đã lưu có thể che khuất thay đổi mặc định.

## Kiểm thử Android Auto

Dùng điện thoại hỗ trợ Android Auto và [Desktop Head Unit (DHU) của Google](https://developer.android.com/training/cars/testing/dhu) hoặc xe đang đỗ. Máy ảo điện thoại chỉ chạy bài kiểm tra điều hướng không thay thế được bước này.

Chạy `python3 scripts/emulator.py test --flavor auto --orientation landscape` để kiểm tra nhanh bản Auto độc lập trên màn hình ngang. Các ca kiểm tra menu khởi động, chuyển sang trình duyệt, âm thanh sau tải lại, tỷ lệ video và Quay lại để thoát toàn màn hình. Kiểm tra Projection riêng với DHU hoặc xe theo các bước dưới đây.

### Kết nối DHU qua ADB trên Linux

1. Chạy `python3 scripts/dhu.py install` để cài DHU từ Android SDK. Trên Linux x86_64, công cụ dùng thư viện C++ của NDK trong dự án nếu có. Biến môi trường của DHU chỉ áp dụng cho tiến trình này.
2. Trên điện thoại, bật USB debugging và chế độ nhà phát triển trong Android Auto. Chọn **Start head unit server**. Kết nối USB, chấp nhận yêu cầu gỡ lỗi và chọn serial bằng `adb devices`. Cài bản cần thử theo [hướng dẫn phát hành](../RELEASE.md#kiểm-tra-bản-mobile). Để xác minh bản phân phối, cài từ CH Play bằng tài khoản tester.
3. Thay `SERIAL` bằng mã điện thoại và chạy hai lệnh sau. Khi chỉ có một điện thoại đã cấp quyền, có thể bỏ `--serial SERIAL`.

```bash
python3 scripts/dhu.py doctor --serial SERIAL
python3 scripts/dhu.py run --serial SERIAL --profile default_720p
```

4. `doctor` kiểm tra phiên bản DHU, Android Auto, bản SumiCar và khai báo CarService. `run` chọn cổng trống trên máy tính, nối đến cổng 5277 trên điện thoại và khởi chạy DHU. Chọn `--profile default_wide` để thử màn hình thấp. Với `mobileDebug`, thêm `--package com.nttng.dev.sumicar.debug` cho cả hai lệnh. Với `autoDebug`, dùng `--package com.nttng.dev.sumicar.auto.debug`.
5. Chấp nhận thiết lập trên điện thoại, mở SumiCar từ màn hình DHU và thử theo danh sách bên dưới. Thoát DHU hoặc nhấn Ctrl+C để công cụ gỡ cổng đã tạo. Dừng head unit server trên điện thoại. Nếu kết nối lỗi, kiểm tra USB, trạng thái cấp quyền và head unit server. Cách đọc số liệu trên bản debug có trong [hướng dẫn toàn màn hình web](web-fullscreen.md#đọc-kết-quả).

### Kết quả cần ghi lại

- **Trước khi kết nối:** xác nhận versionCode, nguồn cài và các phím tắt trong menu nổi trên điện thoại. Mở Web browser từ nút menu nổi. Thử nhập URL, Quay lại và rời YouTube khi đang phát.
- **Trên DHU hoặc xe đang đỗ:** ghi rõ Android Auto có liệt kê ứng dụng không, mở được danh mục media hay giao diện chiếu, khi mở mới có chọn sẵn YouTube không, có thể bật Thư mục trong cấu hình Ô tô và mở từ menu nổi không, có tải được YouTube, FPT Play, TikTok và Web browser từ nút menu nổi không. Thử mục Toàn màn hình trong danh sách bên dưới các phím tắt khi đang phát video và dùng Quay lại để thoát. Nếu chỉ thấy media, ghi nhận Projection chưa mở được, không đánh dấu đạt dựa trên kết quả điện thoại.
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

## Chẩn đoán YouTube tự tạm dừng

1. Trên điện thoại, mở **Cài đặt → Khác → Chẩn đoán phát video → Cho phép**. Mặc định tính năng này tắt.
2. Khi xe đang đỗ, thử phát video rồi nhấn Next trên thanh điều khiển và trên đầu xe. Khi gặp lỗi, mở lại cùng mục trên điện thoại để xem các sự kiện theo thứ tự. Thời gian tính bằng mili giây từ sự kiện đầu tiên sau khi bật hoặc xóa.
3. Chọn **Xóa** để bắt đầu ghi lại từ đầu. **Dừng** sẽ tắt và xóa nhật ký. Ứng dụng giữ tối đa 100 sự kiện trong RAM đến khi tiến trình kết thúc. Nhật ký này chỉ gồm thời gian tương đối và mã sự kiện cố định, không lưu URL, từ khóa tìm kiếm, tài khoản hay tên video. Ứng dụng không tự gửi nhật ký.

| Mã sự kiện | Cách đọc |
| --- | --- |
| `CONTROL_NEXT`, `SESSION_NEXT` | Lệnh Next từ thanh điều khiển WebView hoặc phiên media. Previous có mã tương ứng. |
| `YOUTUBE_CAR_PLAYING`, `YOUTUBE_PHONE_PLAYING` | Trang trên xe hoặc điện thoại báo đang phát. |
| `PHONE_TO_CAR`, `CAR_TO_PHONE`, `PHONE_MIRROR_PAUSED` | Chuyển quyền phát giữa hai màn hình hoặc tạm dừng bản sao trên điện thoại. |
| `FOCUS_PAUSE`, `NOISY_OUTPUT_PAUSE` | Ứng dụng gọi tạm dừng do mất quyền phát âm thanh hoặc thay đổi đầu ra âm thanh. |
| `CAR_UNKNOWN`, `CAR_DISCONNECT_PAUSE`, `CAR_SERVICE_PAUSE` | Truy vấn chưa rõ kết quả, tạm dừng do ngắt kết nối đã xác nhận hoặc do dịch vụ xe đóng. |
| `YOUTUBE_WEB_PAUSE`, `STALE_PAUSE_IGNORED` | WebView báo tạm dừng hoặc ứng dụng đã bỏ qua kết quả trả về muộn. Xem các sự kiện trước đó để tìm lệnh khởi đầu. |

Bài kiểm tra `carYoutubeNextKeepsPlaying` dùng trang cục bộ với video tạo từ canvas. Bài kiểm tra đợi đồng hồ video mới tiến ít nhất 0,5 giây sau mỗi lần Next, đối chiếu mục đang phát trong phiên media rồi thử tạm dừng thủ công. Cần thử riêng dịch vụ YouTube thật qua DHU hoặc xe.

## Điều khiển bằng giọng nói

1. Trên điện thoại Android 13 trở lên, cấp quyền micrô cho SumiCar và kiểm tra dịch vụ nhận dạng. Chọn **Cài đặt → Điều khiển bằng giọng nói → Ngôn ngữ** để đổi ngôn ngữ nhận dạng.
2. Mở **Cài đặt → Menu nổi → Ô tô** hoặc **Điện thoại** để sắp xếp mục **Điều khiển bằng giọng nói**. Mục này mặc định bật ở cả hai chế độ. Trong **Cài đặt → Tổ hợp phím**, chọn phím và kiểu nhấn rồi gán cùng tác vụ. Phím đã gán tìm YouTube ở bản 308 và 309 chuyển sang tác vụ chung. Đầu xe có thể giữ riêng một số phím.
3. Khi xe đang đỗ, chọn mic trong menu nổi. Tên ở đầu màn hình cho biết nơi tìm mặc định. Nói “Mở nhạc thiếu nhi” để tìm “nhạc thiếu nhi” trên YouTube, TikTok hoặc FPT Play đang mở. Tab Trình duyệt dùng Google. Nói “Tìm bóng đá trên FPT Play” để đổi đích, “Mở TikTok” để về trang chủ, “Tạm dừng” hoặc “Tiếp tục” để điều khiển video trên trang. Tìm kiếm mở danh sách kết quả. Khi trang yêu cầu mic trên xe, SumiCar cần người dùng xác nhận trước khi thu.
4. Nếu dịch vụ chỉ gửi bản tạm, sau 2 giây chữ không đổi, SumiCar dừng thu và chờ thêm tối đa 1 giây cho kết quả cuối. Chọn **Xong** để kết thúc sớm, **Thử lại** nếu nhận dạng lỗi, **Hủy bỏ** hoặc Quay lại để hủy cả lệnh đang chờ. Nhập liệu bằng giọng nói có lựa chọn bàn phím riêng.
5. Để xác minh nguồn âm, đặt điện thoại ngoài tầm nghe của người nói và thử nói gần micrô xe. Thử theo chiều ngược lại với từ khóa khác. Kiểm tra hủy, im lặng, từ chối quyền, ngắt kết nối và tìm lần tiếp theo.

Chỉ phiên Android Auto Projection có nguồn âm của đầu xe. Bản Auto độc lập chạy trên thiết bị dùng micrô hệ thống. Android Auto phải cung cấp luồng ghi âm và dịch vụ nhận dạng phải hỗ trợ [EXTRA_AUDIO_SOURCE](https://developer.android.com/reference/android/speech/RecognizerIntent#EXTRA_AUDIO_SOURCE). Dịch vụ bỏ qua tham số này có thể tự mở micrô điện thoại. Bài kiểm tra Waydroid dùng nguồn PCM mô phỏng nên không xác minh được lựa chọn micrô của dịch vụ thực.
