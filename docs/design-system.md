# Design System của SumiCar

Dùng hướng dẫn này khi sửa giao diện Android của SumiCar trên điện thoại và màn hình xe. Phong cách lấy cảm hứng từ Nothing OS, với nền đen, các nhóm điều khiển bo tròn và màu đỏ dành cho trạng thái cần chú ý. Giữ nguyên nội dung và bộ điều khiển do website cung cấp.

[AppTheme.Sumicar](../fermata/src/main/res/values/theme_sumicar.xml) là chủ đề mặc định. Người dùng vẫn có thể chọn chủ đề khác. Với thành phần đổi màu theo chủ đề, ưu tiên thuộc tính như `?attr/colorSecondary` hoặc `?android:attr/textColorPrimary`. Với menu nổi và bảng điều khiển dùng bảng màu cố định, tham chiếu [tài nguyên màu dùng chung](../fermata/src/main/res/values/sumicar.xml). Khi thay đổi một giá trị dùng ở nhiều màn hình, cập nhật tài nguyên chung và kiểm tra các nơi sử dụng.

## Màu và chữ

| Vai trò | Giá trị mặc định | Dùng cho |
|---|---|---|
| Nền | `#000000` | Màn hình và thanh công cụ |
| `nav_surface` | `#202022` | Thẻ, nút nổi, phím tắt chưa chọn |
| `nav_outline` | `#39393B` | Viền mảnh trên nền tối |
| `nav_selected` | `#F4F3EF` | Chữ, biểu tượng và nền phím tắt đang chọn |
| `nav_accent` | `#D92121` | Công tắc bật, tiến trình, nút phát và viền khi có tiêu điểm |
| Chữ phụ và gợi ý | `#D1D1D4` và `#A8A8AC` | Mô tả và gợi ý nhập liệu theo chủ đề |

Dùng **dp** cho kích thước, **sp** cho chữ. Tiêu đề Cài đặt dùng sans-serif 28sp, tối đa hai dòng. Tên tùy chọn dùng sans-serif-medium. Nhãn phím tắt tự co từ 13sp đến 10sp và có thể xuống hai dòng. Thời gian phát dùng monospace 13sp để các chữ số giữ nguyên vị trí.

## Thành phần

| Thành phần | Kích thước và khoảng cách | Nguồn |
|---|---|---|
| Thư viện | Danh sách đệm 8dp, thẻ cách mỗi cạnh 4dp, góc 18dp theo chủ đề | [Danh sách](../fermata/src/main/res/layout/media_items_list_view.xml) · [Nền thẻ](../fermata/src/main/res/drawable/media_item_bg.xml) |
| Cài đặt | Lề danh sách 14dp. Hàng chính cao tối thiểu 64dp, hàng con 56dp. Góc ngoài nhóm 24dp, góc tiếp giáp 5dp. Khoảng cách trong nhóm 2dp, giữa nhóm 12dp | [Bố cục](../fermata/src/main/res/layout/settings_screen.xml) · [Hàng tùy chọn](../fermata/src/main/java/me/aap/fermata/ui/view/SettingsPreferenceView.java) |
| Ô địa chỉ và bộ lọc | Góc 24dp, viền 1dp, đệm ngang 12dp và dọc 4dp | [Nền ô nhập](../fermata/src/main/res/drawable/toolbar_field.xml) |
| Menu bật lên | Nền `#303033`, viền `#505054` dày 1dp, góc 24dp. Dùng `SettingsPopupTheme` và cắt nội dung theo đường viền | [Nền menu](../fermata/src/main/res/drawable/settings_popup.xml) · [Khởi tạo](../fermata/src/main/java/me/aap/fermata/ui/activity/MainActivityDelegate.java) |
| Hộp thoại Material | Góc 24dp qua `SumicarDialogShape`. Biểu mẫu M3U dùng cùng kiểu hàng với Cài đặt | [Chủ đề](../fermata/src/main/res/values/theme_sumicar.xml) · [Biểu mẫu](../fermata/src/main/java/me/aap/fermata/vfs/VfsProviderBase.java) |
| Điều khiển video | Nền `#DD1C1C1E` theo thứ tự ARGB, góc 28dp, rộng tối đa 480dp, lề ngang 12dp, cách đáy 20dp | [Nền](../fermata/src/main/res/drawable/playback_panel.xml) · [Kiểu điều khiển](../fermata/src/main/res/values/playback.xml) · [Vị trí](../fermata/src/main/res/layout/main_activity_floating.xml) |

## Menu nổi

Trên điện thoại và giao diện xe, dành toàn bộ chiều cao cho nội dung. Thanh điều hướng dưới vẫn giữ trạng thái tab trong mã và được ẩn khỏi bố cục. Thanh tiêu đề Cài đặt chỉ gồm nút quay lại và tên màn hình.

- **Nút nổi** có ba đường kính 48, 56 và 64dp. Mặc định đặt bên phải, cỡ 56dp, độ đậm 94%, luôn hiện khi duyệt nội dung. Người dùng có thể chọn độ đậm 30–100% và thời gian tự ẩn 3, 5 hoặc 10 giây. Chạm vào nội dung để hiện lại nút.
- **Cử chỉ** gồm chạm hoặc vuốt lên để mở, nhấn giữ rồi kéo để đặt vị trí tự do. Lưu vị trí theo tỷ lệ để giữ nút trong vùng thao tác khi xoay màn hình.
- **Phím tắt** chia đều chiều rộng, cao 86dp, góc 20dp, biểu tượng 24dp. Tab đang mở có nền sáng, chữ và biểu tượng đen. Phân biệt trạng thái đang chọn với viền đỏ khi điều hướng bằng phím.
- **Tùy chỉnh** tại Cài đặt → Menu nổi. Kéo để đổi thứ tự trong từng nhóm. Luôn giữ mục Cài đặt, kể cả khi người dùng tắt mọi tùy chọn.

| Cấu hình | Mục bật mặc định |
|---|---|
| Ô tô | YouTube, FPT Play, Trình duyệt, Toàn màn hình, Thoát và Cài đặt |
| Điện thoại | Các mục trên cùng Dấu trang và Làm mới |

Toàn màn hình nằm trong nhóm **Tác vụ khác**, bên dưới các phím tắt chính. Bản xem trước thể hiện cấu hình đã chọn. Menu thực tế lọc theo ngữ cảnh. Toàn màn hình trang, Dấu trang và Làm mới cần màn web. Bài hát hiện tại cần nội dung hiện tại hoặc gần đây. Hiệu ứng âm thanh cần trình phát hỗ trợ hiệu ứng. Trên giao diện chiếu, thao tác Thoát sẽ khởi động lại ứng dụng.

Khi thêm mục mới, khai báo trong [FloatingMenu](../fermata/src/main/java/me/aap/fermata/ui/fragment/FloatingMenu.java), giữ ổn định tên khóa đã lưu, thêm nhãn [tiếng Anh](../fermata/src/main/res/values/floating_menu.xml) và [tiếng Việt](../fermata/src/main/res/values-vi/floating_menu.xml). Kiểm tra cả [trình chỉnh sửa](../fermata/src/main/java/me/aap/fermata/ui/fragment/MenuEditor.java) và menu thật. Xem [MenuButton](../fermata/src/main/java/me/aap/fermata/ui/view/MenuButton.java) khi sửa cử chỉ hoặc vị trí.

## Toàn màn hình và phát media

| Trạng thái | Nút nổi | Điều khiển SumiCar |
|---|---|---|
| Duyệt nội dung, phát nhạc, video chia màn hình | Theo cấu hình | Ẩn |
| Toàn màn hình trang web | Ẩn | Nút cứu hộ tùy chọn. Giữ video xem trước trong trang |
| Video web toàn màn hình | Ẩn | Nút cứu hộ tùy chọn. Website hoặc trình duyệt xử lý thao tác phát |
| Video gốc toàn màn hình | Ẩn | Phủ lên video, giữ nguyên kích thước khung hình |

Trong **Cài đặt → Toàn màn hình web**, người dùng có thể tắt nút cứu hộ, đổi góc trên bên phải sang bên trái và chỉnh độ đậm từ 10 đến 100%. Mặc định nút rộng 48dp, cách cạnh bên 12dp và cách cạnh trên 60dp để tránh hàng điều khiển của trình phát, độ đậm 25%. Chạm để thoát toàn màn hình. Giữ 2 giây để tạo WebView mới và mở lại địa chỉ trang. Dữ liệu chưa lưu trong trang có thể mất.

Trên điện thoại và Android Auto, WebView nhận thao tác trong khung video riêng. Mỗi lần mở video toàn màn hình tạo một phiên mới. Khi SumiCar yêu cầu thoát, ứng dụng giữ khung video đến khi WebView xác nhận hoặc hết thời gian chờ 1,5 giây. Khi trang tự thoát, SumiCar gỡ khung video và trả quyền chạm cho trang. Thông báo thoát video không đóng chế độ toàn màn hình trang.

[WebRecovery](../modules/web/src/main/java/me/aap/fermata/addon/web/WebRecovery.java) đặt nút bên ngoài WebView. Khi trình dựng trang không phản hồi, ứng dụng đề nghị mở lại trang và tự ẩn đề nghị khi trang phản hồi. Nếu trình dựng trang dừng, mặc định ứng dụng tự mở lại trang một lần. Nếu gặp sự cố lần nữa trong 30 giây hoặc người dùng tắt tự phục hồi, chờ người dùng chọn **Mở lại trang**. Với YouTube, dùng vị trí gần nhất trong phiên nếu có. Sau khi khởi động lại ứng dụng, tùy chọn tiếp tục video gần nhất của YouTube vẫn quyết định việc mở lại video. Khi luồng giao diện Android bị chặn, nút cứu hộ cũng phải chờ luồng này hoạt động trở lại.

Trong **Cài đặt → Tiện ích → YouTube → Cử chỉ trên ô tô**, chọn tác vụ cho từng hướng vuốt. Mặc định, vuốt xuống thoát toàn màn hình, vuốt lên mở cài đặt của trình phát YouTube nếu có, vuốt trái tua lùi 10 giây và vuốt phải tua tiến 10 giây. Có thể gán phát hoặc tạm dừng, tăng hoặc giảm tốc độ mỗi lần 0,25× (từ 0,25× đến 2×), hoặc tắt riêng từng hướng.

Cử chỉ chỉ áp dụng cho video YouTube toàn màn hình trên ô tô. Vuốt một ngón ít nhất 60dp theo chiều ngang hoặc dọc, bắt đầu ngoài nút điều khiển và thanh tua. Toàn màn hình trang web và trình phát trên điện thoại giữ nguyên thao tác của website.

Khi phát video gốc toàn màn hình, chạm một lần để bật hoặc tắt điều khiển. Chạm đúp nửa trái hoặc phải để lùi hoặc tiến 10 giây nếu có thể tua. Bảng tự ẩn sau 3 giây khi đang phát, giữ nguyên khi tạm dừng hoặc kéo thanh tua. Khi rời toàn màn hình, ẩn bảng và khôi phục điều hướng của màn đích.

Tra cứu [BodyLayout](../fermata/src/main/java/me/aap/fermata/ui/view/BodyLayout.java) để phân biệt chia màn hình và toàn màn hình, [ControlPanelView](../fermata/src/main/java/me/aap/fermata/ui/view/ControlPanelView.java) cho bộ điều khiển gốc và [FermataChromeClient](../modules/web/src/main/java/me/aap/fermata/addon/web/FermataChromeClient.java) cho WebView.

## Kiểm tra khi sửa giao diện

- Kiểm tra dọc và ngang với nhãn tiếng Việt dài như “Toàn màn hình”. Thử cỡ chữ lớn, tiêu điểm bàn phím và vùng chạm sát cạnh.
- Đổi thứ tự, tắt hết phím tắt, mở lại Cài đặt rồi khôi phục mặc định. Xác nhận cấu hình điện thoại và ô tô độc lập.
- Thử từng trạng thái phát trong bảng trên. Kiểm tra nút Quay lại, chiều cao nội dung và số bộ điều khiển nhìn thấy.
- Với màn xe, phân biệt danh mục media và giao diện chiếu theo [hướng dẫn Android Auto](android-auto.md#kiểm-thử-android-auto).
