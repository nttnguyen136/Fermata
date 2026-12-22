# Điều khiển video web toàn màn hình trên SumiCar

Áp dụng cho [WebVideoControls](../modules/web/src/main/java/me/aap/fermata/addon/web/WebVideoControls.java) trong [phiên video CSS](web-fullscreen.md). Trang web và khung riêng của WebView vẫn tự xử lý thao tác.

## Bố cục

[PlayerControlView của Media3](https://github.com/androidx/media/blob/release/libraries/ui/src/main/res/layout/exo_player_control_view.xml) đặt Previous, tua lùi, Play/Pause, tua tiến và Next ở giữa. Thanh tua nằm trên hàng thời gian và các nút phụ. SumiCar dùng bố cục sau khi nguồn hỗ trợ cả hai hướng.

```text
    │◀     ↶10    ( ▶ )    10↷    ▶│

  1×   00:34 ━━●━━━━━━━━━━━━━━ 09:18   ⛶
```

- Giữ Play/Pause 64dp ở tâm màn hình theo cả hai hướng xoay. Hai nút tua 10 giây nằm đối xứng. Previous bên trái và Next bên phải, mỗi nút phụ 48dp. Phản hồi tua và tốc độ nằm phía trên.
- [Mã điều khiển video](../modules/web/src/main/res/raw/web_video.js) kiểm tra từng hướng dựa trên API hoặc nút của trình phát YouTube chứa video. Khi ẩn một nút, giữ nguyên vị trí các nút khác. Nếu trang thay tài liệu hoặc gỡ video, phiên toàn màn hình kết thúc.
- Giữ một hàng dưới cùng gồm tốc độ, thời gian đã phát, thanh tua co giãn, tổng thời lượng và thoát. Khi thiếu chiều rộng, ẩn tổng thời lượng để dành chỗ cho thanh tua.

## Thao tác và khả năng tiếp cận

- Giữ chạm đúp trái/phải để lùi/tiến 10 giây và nhấn giữ để phát 2× như [YouTube trên Android](https://support.google.com/youtube/answer/7509567?co=GENIE.Platform%3DAndroid&hl=vi). Khôi phục tốc độ trước đó khi thả hoặc hủy. Không nhận vuốt trên bảng hay khi kéo thanh tua. Giữ [cấu hình vuốt riêng của SumiCar](design-system.md#toàn-màn-hình-và-phát-media).
- Giữ thời gian tự ẩn 3 giây khi phát. Khi tạm dừng hoặc kéo thanh tua, giữ bảng nếu đang hiện. Khi thử với TalkBack, kiểm tra xem người dùng có đủ thời gian chọn nút trước khi bảng ẩn hay không. [YouTube hỗ trợ TalkBack và tùy chỉnh thời gian ẩn](https://support.google.com/youtube/answer/6087602?co=GENIE.Platform%3DAndroid&hl=vi).
- Theo [Android về khả năng tiếp cận](https://developer.android.com/guide/topics/ui/accessibility/apps), dành vùng chạm tối thiểu 48 × 48dp cho mỗi nút và đặt nhãn mô tả hành động. Kiểm tra TalkBack đọc đúng “Phát” hoặc “Tạm dừng”, số giây tua và tốc độ. Kiểm tra nhãn chuyển về video trước và sang video tiếp theo. Cho phép dùng nút để tua, đổi tốc độ và thoát mà không cần cử chỉ.

## Kiểm tra UX

So sánh bố cục hiện tại, cụm nút luôn ở tâm và phương án thích ứng trên cùng video. Đảo thứ tự thử giữa người tham gia. Đo thời gian tạm dừng, số lần bấm nhầm khi tua 20 giây và số lần phải ẩn nút để đọc nội dung trong khung dừng. Thử cả khi cầm một tay. Đặc biệt kiểm tra lần chạm thứ hai khi chạm đúp vào vị trí vừa hiện nút, vì lần chạm đầu đã mở bảng.

Thử Previous và Next ở đầu, giữa và cuối danh sách, kiểm tra không nhầm với tua tiến và không thoát toàn màn hình khi chuyển video. Dừng ở khung có phụ đề, ẩn và hiện bảng, xoay máy rồi thử lại với chữ lớn và TalkBack. Xác nhận hình không dịch chuyển, mọi nút đều tiếp cận được và kéo thanh tua không làm thoát toàn màn hình.
