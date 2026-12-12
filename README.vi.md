# YTM-A

[English](README.md) · **Tiếng Việt**

Client YouTube Music cho Android: nhẹ, tối giản, đăng nhập bằng tài khoản riêng, tách khỏi tài khoản Google trên máy.
Lấy ý tưởng từ [ytm-rs](https://github.com/grapedjuice/ytm-rs).

APK khoảng 2,9 MB · khởi động lạnh khoảng 140 ms · khoảng 90 MB RAM khi phát nền (thời gian khởi động và RAM đo trên máy Xiaomi chạy Android 16, trước đợt làm lại giao diện).

## Tính năng

- **Đăng nhập riêng**: đăng nhập Google trong WebView riêng của app, không dùng tài khoản trên máy. Bắt buộc đăng nhập; bài hát trong thư viện, playlist và album lấy từ tài khoản của bạn.
- **Thiết kế kiểu báo/sách**: tối giản "giấy và mực", nền sáng hoặc tối (hoặc theo máy), tiêu đề dùng font serif (Playfair Display, EB Garamond), chữ giao diện dùng sans (Be Vietnam Pro), icon nét mảnh Lucide.
- **Trang chủ, Thư viện, Tìm kiếm** (bài hát, nghệ sĩ, album, kèm tìm kiếm gần đây), trang album, playlist và nghệ sĩ.
- **Màn Đang phát**: thanh tua dạng spectrum, vuốt ngang ảnh bìa để xem lời, xáo trộn và lặp lại, danh sách chờ (bấm để chuyển bài, bỏ bài, giữ và kéo để đổi thứ tự), thêm bài vào playlist.
- **Menu bài hát**: nhấn giữ một bài ở bất kỳ danh sách nào để Phát tiếp theo, Thêm vào danh sách chờ, Thêm vào playlist (hoặc tạo playlist riêng tư mới) và Tải xuống.
- **Âm thanh Premium**: tài khoản có YouTube Music Premium được phát khoảng 256 kbps (Opus itag 774 / AAC 141); không có Premium thì Opus khoảng 130–150 kbps.
- **Lịch sử nghe**: bài nghe được báo về tài khoản giống app chính thức, nên Lịch sử, Nghe lại và gợi ý cập nhật theo những gì bạn nghe ở đây (tắt được).
- **Radio tự phát tiếp**: hàng đợi sắp hết thì tự thêm radio của bài đang phát.
- **Tải offline**: giữ nguyên file gốc (Opus/AAC, không mã hóa lại), nghe được khi không có mạng. Tải từng bài hoặc cả album/playlist, tiến độ hiện trên mọi danh sách. Mặc định chỉ tải qua Wi-Fi.
- **Lời bài hát**: lời đồng bộ từ LRCLib (tắt được), không có thì dùng lời thường của YouTube Music.
- **Hẹn giờ tắt**: 15/30/45/60 phút (nhỏ dần trong 10 giây cuối) hoặc khi hết bài đang phát.
- **Cân bằng âm lượng**: chỉ giảm bài thu quá to, không bao giờ tăng.
- **Livestream** (ví dụ các station 24/7) phát qua HLS, hiện nhãn TRỰC TIẾP thay cho thanh tua.
- **Link**: mở `music.youtube.com/watch?v=…`, `youtube.com/watch?v=…` hoặc `youtu.be/…` bằng app để phát bài đó kèm radio.
- **Ngôn ngữ**: tiếng Anh và tiếng Việt, theo ngôn ngữ của máy. Từ Android 13 có thể chọn ngôn ngữ riêng cho app trong cài đặt hệ thống.

## Build

Cần JDK 21 và Android SDK (compileSdk 37).

```bash
./gradlew :app:assembleRelease   # app/build/outputs/apk/release/app-release.apk
```

Test (`-Plive` chạy thêm các test gọi YouTube thật):

```bash
./gradlew :app:testDebugUnitTest -Plive
```

## Kiến trúc

| Gói | Vai trò |
|---|---|
| `auth/` | WebView đăng nhập trong tiến trình riêng `:auth`, cookie mã hóa bằng khóa Android Keystore, ký request bằng SAPISIDHASH |
| `innertube/` | Client `WEB_REMIX` (API của music.youtube.com): Home, thư viện, tìm kiếm, trang album/playlist, radio, lời bài hát |
| `stream/` | `StreamResolver`: InnerTube `/player` với client **VISIONOS** (URL trực tiếp, không cần giải signature hay PO token), bị từ chối thì thử **IOS_PRODUCER**. Khi có Premium và bật "Chất lượng cao", dùng trước player **WEB_REMIX** đã đăng nhập (itag 774/141, ~256 kbps); chữ ký `sig`/`n` được giải bằng `JsSolver`: bộ giải EJS của yt-dlp chạy trong androidx JavaScriptSandbox (V8 tách biệt của WebView hệ thống). Livestream và mạng từ chối hoặc cắt luồng file dùng HLS (itag 234) |
| `playback/` | `GoogleVideoDataSource` (tải theo khúc `&range=` 512 KiB, gặp 403 thì phân giải lại), cache đĩa 200 MB, tải offline, `MediaSessionService`, `PlayReporter` (báo lượt phát và thời gian nghe cho lịch sử tài khoản) |
| `lyrics/` | LRCLib và lời của YouTube Music |
| `ui/` | Compose; bộ token theme ở `ui/theme` (component không viết cứng màu); icon Lucide chuyển từ file SVG gốc bằng `scripts/lucide2kt.py` |

Định nghĩa client VISIONOS/IOS_PRODUCER lấy theo ytm-rs (`src/innertube.rs`, 12/2026). Khi YouTube đổi thì cập nhật cùng.

## Độ bền

- **Mạng cắt luồng file ở 1 MiB** (ytm-rs ghi nhận từ 11/2026): `GoogleVideoDataSource` ném `StreamCutOff`, `PlaybackService` chuyển bài hiện tại và các bài sau sang HLS, phát tiếp từ đúng vị trí. Thử bằng `adb shell setprop debug.ytma.hls 1` (tắt: `0`) rồi mở lại app.
- **Link luồng vừa lấy vẫn bị 403** (YouTube đòi PO token sau vài MB đầu): bài đó chuyển sang HLS và phát tiếp đúng chỗ; với luồng web Premium thì chỉ bài đó lùi về luồng ẩn danh.
- **Lỗi mạng khi phát**: tự thử lại sau 2 s, 4 s, 8 s; mạng trở lại thì thử ngay. Khi offline thì nhảy tới bài đã tải kế tiếp.
- **RAM**: cache ảnh trong bộ nhớ tối đa 24 MB, trên đĩa 64 MB; Thư viện chỉ tải khi mở tab.

## Riêng tư

- Không Google Play Services, Firebase hay analytics.
- `allowBackup=false` và `data_extraction_rules` loại trừ mọi thứ, nên dữ liệu không lên cloud hay sang máy khác.
- Đăng nhập trong WebView và tiến trình riêng; WebView bị xóa sạch sau khi đăng nhập, metrics của WebView tắt.
- Phát nhạc ẩn danh, trừ khi bật "Chất lượng cao (Premium)" và tài khoản có Premium: khi đó luồng của từng bài được lấy bằng tài khoản (YouTube biết bạn nghe gì). Không có Premium hoặc tắt tùy chọn thì request lấy luồng không gắn với tài khoản.
- Khi bật "Ghi lịch sử nghe" (mặc định), mỗi bài phát được báo về tài khoản giống music.youtube.com (một lần báo phát, rồi thời gian đã nghe), nên hiện trong lịch sử YouTube Music, mục Nghe lại và gợi ý. Tắt trong Cài đặt nếu không muốn bài nghe gắn với tài khoản.
- Tìm kiếm gần đây lấy từ lịch sử tìm kiếm của tài khoản; nếu lịch sử đó trống (đang tắt hoặc tạm dừng), app hiện 15 lần tìm gần nhất lưu trên máy, xóa khi đăng xuất.
- Bộ giải JavaScript chạy trong sandbox tách biệt, không có mạng hay DOM; chỉ script player của YouTube được chạy trong đó.
- LRCLib chỉ nhận tên bài và nghệ sĩ.

## Giới hạn đã biết

- Tải offline dùng cùng luồng, nên có thể lỗi ở mạng mà YouTube từ chối luồng file.
- Ảnh bìa của bài đã tải nằm trong cache ảnh (64 MB), có thể mất khi offline lâu.
- Mạng cắt luồng file ở 1 MiB thì chưa tải offline được (chưa có tải qua HLS).

## Ghi công

- [ytm-rs](https://github.com/grapedjuice/ytm-rs): định nghĩa client và cách API của YouTube Music hoạt động.
- Font: Playfair Display, EB Garamond, Be Vietnam Pro (SIL OFL 1.1). Icon: [Lucide](https://lucide.dev) (ISC). Bộ giải chữ ký: ejs của yt-dlp (Unlicense, kèm meriyah ISC và astring MIT). Văn bản giấy phép nằm trong [`third_party/`](third_party).

## Giấy phép

[GPL-3.0](LICENSE)
