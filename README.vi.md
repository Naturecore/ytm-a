# YTM-A

[English](README.md) · **Tiếng Việt**

Client YouTube Music cho Android: nhẹ, tối giản, đăng nhập bằng tài khoản riêng, tách khỏi tài khoản Google trên máy.
Lấy ý tưởng từ [ytm-rs](https://github.com/grapedjuice/ytm-rs).

APK khoảng 2,4 MB · khởi động lạnh khoảng 140 ms · khoảng 90 MB RAM khi phát nền (đo trên máy Xiaomi chạy Android 16).

## Tính năng

- **Đăng nhập riêng**: đăng nhập Google trong WebView riêng của app, không dùng tài khoản trên máy. Bắt buộc đăng nhập; bài đã thích, playlist và album lấy từ tài khoản của bạn.
- **Home, Thư viện, Tìm kiếm**, trang album/playlist, màn phát nhạc toàn màn hình có thanh tua, xáo trộn và lặp lại.
- **Radio tự phát tiếp**: hàng đợi sắp hết thì tự thêm radio của bài đang phát.
- **Tải offline**: giữ nguyên file gốc (Opus/AAC, không mã hóa lại), nghe được khi không có mạng. Mặc định chỉ tải qua Wi-Fi.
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
| `stream/` | `StreamResolver`: InnerTube `/player` với client **VISIONOS** (URL trực tiếp, không cần giải signature hay PO token), bị từ chối thì thử **IOS_PRODUCER**. Livestream và mạng cắt luồng file dùng HLS (itag 234) |
| `playback/` | `GoogleVideoDataSource` (tải theo khúc `&range=` 512 KiB, gặp 403 thì phân giải lại), cache đĩa 200 MB, tải offline, `MediaSessionService` |
| `lyrics/` | LRCLib và lời của YouTube Music |
| `ui/` | Compose; bộ token theme ở `ui/theme` (component không viết cứng màu) |

Định nghĩa client VISIONOS/IOS_PRODUCER lấy theo ytm-rs (`src/innertube.rs`, 12/2026). Khi YouTube đổi thì cập nhật cùng.

## Độ bền

- **Mạng cắt luồng file ở 1 MiB** (ytm-rs ghi nhận từ 11/2026): `GoogleVideoDataSource` ném `StreamCutOff`, `PlaybackService` chuyển bài hiện tại và các bài sau sang HLS, phát tiếp từ đúng vị trí. Thử bằng `adb shell setprop debug.ytma.hls 1` (tắt: `0`) rồi mở lại app.
- **Lỗi mạng khi phát**: tự thử lại sau 2 s, 4 s, 8 s; mạng trở lại thì thử ngay. Khi offline thì nhảy tới bài đã tải kế tiếp.
- **RAM**: cache ảnh trong bộ nhớ tối đa 24 MB, trên đĩa 64 MB; Thư viện chỉ tải khi mở tab.

## Riêng tư

- Không Google Play Services, Firebase hay analytics.
- `allowBackup=false` và `data_extraction_rules` loại trừ mọi thứ, nên dữ liệu không lên cloud hay sang máy khác.
- Đăng nhập trong WebView và tiến trình riêng; WebView bị xóa sạch sau khi đăng nhập, metrics của WebView tắt.
- Phát nhạc ẩn danh: request lấy luồng nhạc không gắn với tài khoản.
- LRCLib chỉ nhận tên bài và nghệ sĩ.

## Giới hạn đã biết

- Chưa có chất lượng Premium (~256 kbps) vì phát ẩn danh.
- Ảnh bìa của bài đã tải nằm trong cache ảnh (64 MB), có thể mất khi offline lâu.
- Mạng cắt luồng file ở 1 MiB thì chưa tải offline được (chưa có tải qua HLS).

## Giấy phép

[GPL-3.0](LICENSE)
