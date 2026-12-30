# Toàn màn hình web của SumiCar

Trên điện thoại và Android Auto, [FermataChromeClient](../modules/web/src/main/java/me/aap/fermata/addon/web/FermataChromeClient.java) quản lý ba chế độ. Đối chiếu [quy tắc hiển thị và cử chỉ](design-system.md#toàn-màn-hình-và-phát-media) khi sửa giao diện.

| Chế độ | Điểm vào | Nơi nhận chạm | Thoát |
|---|---|---|---|
| Trang | `toggleFullScreen()` từ menu nổi | WebView vẫn cuộn được | Gỡ chế độ video của Activity |
| Video CSS | `requestVideo()` hoặc yêu cầu toàn màn hình của trang được JavaScript xử lý | [WebVideoControls](../modules/web/src/main/java/me/aap/fermata/addon/web/WebVideoControls.java) phủ trên WebView | Android gỡ bảng ngay và gửi lệnh khôi phục CSS đúng phiên |
| Khung riêng của WebView | `onShowCustomView()` | Khung do WebView cung cấp, WebView ban đầu được ẩn | Chờ `onHideCustomView()` hoặc hết thời gian chờ 1,5 giây |

Trên điện thoại và Android Auto, [FloatingMenu](../fermata/src/main/java/me/aap/fermata/ui/fragment/FloatingMenu.java) nhận thao tác **Toàn màn hình**. Thanh điều hướng ẩn vẫn giữ trạng thái chọn YouTube, FPT Play và TikTok. Mục **Cài đặt → Toàn màn hình web** điều khiển nút cứu hộ và việc phục hồi WebView. Tắt nút cứu hộ vẫn cho phép mở toàn màn hình từ menu nổi và thoát bằng Quay lại.

## Chặn liên kết ngoài

Trong **Cài đặt → Tiện ích → YouTube, TikTok hoặc FPT Play**, bật hoặc tắt **Chặn liên kết ngoài** cho từng ứng dụng. Mặc định cả ba đều bật trên điện thoại và Android Auto. Trình duyệt vẫn mở được mọi website. Mục **Tên miền ngoại lệ** nhận tên miền như `example.org`, bao gồm cả tên miền phụ. Tắt chặn vẫn giữ danh sách đã lưu.

[WebNavigation](../modules/web/src/main/java/me/aap/fermata/addon/web/WebNavigation.java) kiểm tra điều hướng khung chính, gồm liên kết, chuyển hướng và biểu mẫu. YouTube cho phép `youtube.com` và `youtu.be`, TikTok cho phép `tiktok.com`, FPT Play cho phép `fptplay.vn`. Trang đăng nhập được mở tạm thời từ ứng dụng qua các đường dẫn xác thực đã khai báo. Khi trở lại ứng dụng, quyền tạm thời hết hiệu lực. Nếu URL đã lưu không còn được phép, ứng dụng mở trang chủ. Khung nhúng, video và tài nguyên vẫn có thể tải từ tên miền khác.

Chạy `python3 scripts/emulator.py test --orientation portrait --tests blocksExternalNavigationInAppTabs` để kiểm tra nhập URL, liên kết, popup và chuyển hướng trên cả ba tab. Bộ kiểm thử thêm hai tên miền cục bộ vào ngoại lệ trong phiên chạy và khôi phục cấu hình sau đó.

## Video ngắn

[ShortVideoSession](../modules/web/src/main/java/me/aap/fermata/addon/web/ShortVideoSession.java) chỉ mở toàn màn hình trang. Nút Quay lại thoát toàn màn hình mà vẫn giữ chế độ Video ngắn. Khi rời danh sách ở chế độ Tự động, ứng dụng chỉ thu nhỏ trang nếu chính chế độ Video ngắn đã mở rộng trang.

[short_video.js](../modules/web/src/main/res/raw/short_video.js) theo dõi video chiếm phần lớn vùng nhìn thấy. Sau lượt phát cuối, đợi 500 ms theo mặc định rồi kiểm tra lại video trước khi thử nút của website, cuộn đến video liền kề hoặc vuốt trong WebView. Trang đã đổi video, đang mở bình luận, tạm dừng hoặc không hiển thị sẽ hủy lần chuyển đang chờ. Nhận diện dựa vào đường dẫn và giao diện trang nên cần kiểm tra lại khi website thay đổi.

Chạy `node --test scripts/tests/short_video.test.mjs` để kiểm tra các tình huống bằng DOM mô phỏng. Hai bài kiểm thử Android `shortsStayInlineAndRestorePage` và `autoShortsStayInlineAndRestorePage` dùng HTML cục bộ. Khi kiểm tra trực tiếp, thử YouTube Shorts, TikTok, video ngắn FPT Play, Facebook Reels và Instagram Reels, đối chiếu với một trang video thường trên cùng tên miền.

## Tìm mã liên quan

Giới hạn tìm kiếm theo thư mục nguồn và tên file để tránh shell mở rộng nhiều mẫu đường dẫn trùng nhau.

```bash
rg -n 'objectFit|sumicar-fit|visualViewport' modules/web/src/main -g 'YoutubeWebView.java' -g 'web_video.js'
rg -n 'isRootPage|onBackPressed|tool_bar_back_button' modules/web/src/main fermata/src/main -g 'FptPlayAddon.java' -g 'FloatingMenu.java' -g 'WebBrowserFragment.java'
```

## Lần theo một thao tác

1. [FermataWebView](../modules/web/src/main/java/me/aap/fermata/addon/web/FermataWebView.java) đăng ký kênh `SumicarVideoEvents`. [web_video.js](../modules/web/src/main/res/raw/web_video.js) được chèn khi tài liệu bắt đầu hoặc khi trang tải xong nếu WebView thiếu tính năng chèn sớm. Chỉ nhận sự kiện từ khung chính.
2. Từ menu, ứng dụng mở toàn màn hình trang rồi tìm video đang phát, bật tiếng và nằm trong vùng nhìn thấy. Nếu chỉ có video xem trước tắt tiếng, trang vẫn cuộn được. Yêu cầu từ trình phát có thể chọn trực tiếp phần tử video. Kiểm tra phần tử có thuộc tài liệu chính và CSS có phủ đủ màn hình. Video trong iframe hoặc nút gốc của trình duyệt có thể đi qua khung riêng.
3. Khi CSS áp dụng được, video giữ nguyên phần tử và nguồn phát. Mã phiên đi qua `videoChanged()`. WebView có thể trả số ở dạng số mũ. `videoRequest` loại bỏ phản hồi muộn sau khi đổi trang hoặc thoát. Chỉ phiên đang hoạt động được phép gỡ bảng.
4. Android xử lý chạm, vuốt, nhấn giữ và thanh tua. [YoutubeSwipes](../modules/web/src/main/java/me/aap/fermata/addon/web/yt/YoutubeSwipes.java) cung cấp cấu hình vuốt của YouTube trên xe. Lệnh phát, tua, tốc độ gửi qua `command()`. Bảng lấy trạng thái sau mỗi lệnh, sau đó thăm dò khi cần.
5. Kiểm tra cả Quay lại, nút thoát, chuyển tab, tạm dừng, quay lại ứng dụng và thay WebView. [WebRecovery](../modules/web/src/main/java/me/aap/fermata/addon/web/WebRecovery.java) quản lý nút cứu hộ và phục hồi trang. Khi JavaScript bận, Android vẫn có thể gỡ bảng. Trang phải đợi JavaScript chạy lại để khôi phục CSS. Khi luồng giao diện Android bị chặn, cả nút cứu hộ cũng phải đợi.

## Kiểm tra YouTube trên thiết bị

Chọn **Giữ nguyên kích thước** và phát video ngang 4K trên điện thoại dọc. Kiểm tra cả trong trang, khi mở toàn màn hình và sau khi thoát. Chế độ này dùng `scale-down` để thu nhỏ video vượt kích thước trình phát và giữ nguyên video nhỏ. **Phù hợp nhất** vẫn dùng `contain`.

Thử lần lượt **Làm mới** và `location.reload()` trên cùng trang xem video. Với mỗi cách, kiểm tra khi bật tiếng và khi chủ động tắt tiếng. Đối chiếu `video.muted`, `video.volume` và `movie_player.isMuted()` sau khi video phát lại. Khi trang tự tải lại, mã YouTube dùng `sessionStorage` của tab để chuyển trạng thái âm thanh sang tài liệu mới. Chỉ khôi phục một lần khi loại điều hướng là `reload` và URL trùng khớp.

## Kiểm tra khi tải lại

Khi chọn **Làm mới**, WebView ghi nhận âm lượng của video đang phát có tiếng trong vùng nhìn thấy. Nếu địa chỉ vẫn giữ nguyên, ứng dụng khôi phục âm lượng một lần khi video phát trong vòng 15 giây sau khi tải xong. Thử cả video đang bật tiếng và video xem trước tắt tiếng. Nếu video không có ID riêng, ứng dụng tìm lại video trong khung phát `#movie_player` hoặc `#player-container-id`. Với trang không có các khung này, ứng dụng dùng vị trí cũ khi số video không đổi.

## Chạy kiểm thử trên Linux

Trên Linux x86-64, các lệnh kiểm thử cục bộ mặc định dùng [Waydroid](https://docs.waydro.id/) và Android WebView. Cần JDK 17, Python 3.10+, Android SDK có platform-tools, systemd người dùng và Weston. Đặt `ANDROID_HOME` nếu SDK nằm ngoài `~/Android/Sdk`. Máy đã kiểm chứng dùng Waydroid 1.6.3, Android 13 và Weston 14.

Cài Waydroid theo hướng dẫn của bản phân phối và khởi tạo bằng `sudo waydroid init`. Trên máy mới, mở Waydroid với giao diện đồ họa một lần, kết nối `adb connect IP:5555` với IP từ `waydroid status` và cho phép máy tính kiểm thử khi Android hỏi. Dừng phiên đồ họa bằng `waydroid session stop` nếu muốn dùng Weston chạy nền.

```bash
python3 scripts/emulator.py start
python3 scripts/emulator.py test --orientation both
python3 scripts/emulator.py test --flavor auto --orientation landscape
python3 scripts/emulator.py stop
```

- `start` mở Weston và Waydroid nếu chưa có phiên, tự kết nối ADB và kiểm tra thuộc tính `waydroid.tools_version`. Khi gặp lỗi, xem `journalctl --user -u fermata-weston -u fermata-waydroid`. Lệnh `stop` chỉ dừng phiên do công cụ quản lý và giữ dữ liệu Waydroid. Gradle gỡ bản debug sau kiểm thử.
- `test` nhận `--orientation portrait`, `landscape`, `both` hoặc `current`. Công cụ tạm dùng 720 × 1280 ở 320 dpi, kiểm tra hướng và khôi phục cấu hình khi kết thúc. Với ADB qua TCP, dùng trình chạy tích hợp của Gradle và kiểm tra đúng serial cùng phiên bản Android trong XML.
- Nếu Docker chặn truy cập web từ Waydroid, có thể cài tệp thực thi của gói Ubuntu `tinyproxy-bin` vào `~/.local/opt/fermata/tinyproxy`. Khi tệp này có mặt và Android chưa có proxy, `test` dùng proxy trên loopback qua `adb reverse` trong thời gian chạy, rồi gỡ chuyển tiếp và cấu hình tạm. Không cần đổi chính sách tường lửa.
- Để dùng AVD riêng, cài KVM và chạy `sdkmanager 'emulator' 'system-images;android-35;google_apis;x86_64'`. Thêm `--backend avd` sau từng lệnh `start`, `test` và `stop`. Có thể chọn ảnh khác với `start --backend avd --image 'system-images;android-36;google_apis_playstore;x86_64'`. Lệnh `stop --backend avd` xóa AVD riêng cùng dữ liệu của nó. Quy trình phát hành vẫn tạo AVD riêng.
- [CI](../.github/workflows/mobile-checks.yml) chạy cùng lệnh kiểm thử trên AVD của runner. [Trình kiểm tra JUnit](../scripts/test-phone-navigation.py) đối chiếu mọi phương thức `@Test` của [PhoneNavigationTest](../fermata/src/androidTestMobile/java/me/aap/fermata/ui/PhoneNavigationTest.java) với XML mới đúng thiết bị. Thiếu, trùng, bỏ qua hoặc lỗi đều khiến lượt chạy thất bại.
- Dùng `python3 -m unittest discover -s scripts/tests` để kiểm tra công cụ trên máy phát triển. Xem [kiểm thử Projection](android-auto.md#kiểm-thử-android-auto) cho điện thoại kết nối DHU hoặc xe.

Khi viết test chạm vào nút, dùng `WebTestSupport.awaitTouchable` để chờ nút hiện, được bật và có vùng chạm trên màn hình. Khi đổi tab, lấy WebView từ fragment đang hoạt động. Trên FPT Play, đợi URL trang chủ trước khi nạp lịch sử giả lập để tránh ghi đè trang thử nghiệm.

### Tách lỗi phụ thuộc trạng thái

Dùng cùng thiết bị để chạy riêng một ca, chạy nhóm trong cùng phiên và chạy trọn bộ. Trình chạy kiểm tra tên trước khi build, đối chiếu XML với danh sách yêu cầu và từ chối kết quả thiếu, thừa, trùng, bỏ qua hoặc sai thiết bị. JUnit quyết định thứ tự trong nhóm.

```bash
python3 scripts/emulator.py test --orientation portrait --tests reloadRestoresVideoSound
python3 scripts/emulator.py test --orientation portrait --tests reloadRestoresVideoSound,menuExpandsPlayingBrowserVideo,mainTabsAndBackNavigation,fptRedirectWithoutHistory
python3 scripts/emulator.py test --orientation both
python3 scripts/emulator.py test --flavor auto --orientation landscape
```

Trong `build/phone-tests/`, báo cáo riêng nằm ở `isolated/<tên>/<hướng>/`, nhóm ở `selected/<hướng>/`, toàn bộ ở `<hướng>/`. Bản Auto dùng thêm tiền tố `auto/`. Mỗi lượt cùng loại và hướng thay thế kết quả trước.

[WebTestSupport](../fermata/src/androidTest/java/me/aap/fermata/ui/WebTestSupport.java) mở trình duyệt và nạp [trang phát thử](../fermata/src/androidTest/assets/player.html) dùng chung cho cả hai flavor. Trang tạo hai video từ canvas và một tín hiệu âm thanh Web Audio. Ca tải lại kiểm tra track đang hoạt động, trạng thái tắt tiếng và âm lượng khi số video trên trang thay đổi. Video xem trước phải giữ im lặng. Kiểm tra loa thực tế trên thiết bị. Ca toàn màn hình thử zoom 2× với ba tỷ lệ 16:9, 9:16 và 4:3 khi trang ép `object-fit: cover !important`, sau đó đổi chế độ hiển thị và kiểm tra CSS của trang khi thoát. [Trang chuyển hướng](../fermata/src/androidTest/assets/redirect.html) dùng `location.replace()` trên tab FPT Play.

## Đọc kết quả

Mở `build/phone-tests/<hướng>/` hoặc tải artifact `sumicar-mobile-test-results` trong CI. Mỗi lượt lưu XML, `logcat.txt` và `video.json`. Khi assertion lỗi hoặc quá thời gian, `WebTestSupport.withActivity` chụp màn hình trước khi đóng Activity. Tìm dòng `Failure screenshot` trong log để lấy tên ảnh PNG và xem fragment, URL cùng tiến độ tải. Log chỉ giữ đường dẫn của trang thử nghiệm `sumicar.test`. Nếu không lấy được ảnh tại chỗ, `after-run.png` ghi lại trạng thái sau lượt chạy. Kiểm tra thông tin cá nhân trước khi chia sẻ.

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
