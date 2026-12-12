# YTM-A

**English** · [Tiếng Việt](README.vi.md)

A YouTube Music client for Android: light, minimal, and signed in with its own account, kept apart from the Google accounts on the device.
Inspired by [ytm-rs](https://github.com/grapedjuice/ytm-rs).

APK about 2.4 MB · cold start about 140 ms · about 90 MB RAM while playing in the background (measured on a Xiaomi with Android 16).

## Features

- **Separate login**: Google sign-in in the app's own WebView, never the device's accounts. Login is required; liked songs, playlists and albums come from your account.
- **Home, Library, Search**, album/playlist pages, a full-screen player with seek bar, shuffle and repeat.
- **Radio autoplay**: when the queue runs low, the radio of the current track is appended.
- **Offline downloads**: the original file is kept (Opus/AAC, never re-encoded) and plays without a network. Wi-Fi only by default.
- **Lyrics**: synced lyrics from LRCLib (can be turned off), otherwise YouTube Music's plain lyrics.
- **Sleep timer**: 15/30/45/60 minutes (fading out over the last 10 seconds) or at the end of the current track.
- **Loudness normalization**: only turns down tracks mastered too loud, never up.
- **Livestreams** (e.g. 24/7 stations) play through HLS, with a LIVE badge instead of a seek bar.
- **Links**: open `music.youtube.com/watch?v=…`, `youtube.com/watch?v=…` or `youtu.be/…` with the app to play that track with its radio.
- **Languages**: English and Vietnamese, following the system language. On Android 13+ you can pick the app's language in system settings.

## Build

Needs JDK 21 and the Android SDK (compileSdk 37).

```bash
./gradlew :app:assembleRelease   # app/build/outputs/apk/release/app-release.apk
```

Tests (`-Plive` also runs the tests that call the real YouTube):

```bash
./gradlew :app:testDebugUnitTest -Plive
```

## Architecture

| Package | Role |
|---|---|
| `auth/` | Login WebView in its own `:auth` process, cookie encrypted with an Android Keystore key, SAPISIDHASH signing |
| `innertube/` | The `WEB_REMIX` client (music.youtube.com's API): Home, library, search, album/playlist pages, radio, lyrics |
| `stream/` | `StreamResolver`: InnerTube `/player` with the **VISIONOS** client (direct URLs, no signature deciphering or PO token), falling back to **IOS_PRODUCER**. With Premium and "High quality" on, the signed-in **WEB_REMIX** player first (itag 774/141, ~256 kbps), its `sig`/`n` challenges solved by `JsSolver`: yt-dlp's EJS solver run in androidx JavaScriptSandbox (the system WebView's isolated V8). Livestreams and networks that refuse or cut file streams use HLS (itag 234) |
| `playback/` | `GoogleVideoDataSource` (chunked `&range=` fetches of 512 KiB, re-resolves on 403), 200 MB disk cache, offline downloads, `MediaSessionService` |
| `lyrics/` | LRCLib + YouTube Music lyrics |
| `ui/` | Compose; theme tokens in `ui/theme` (components never hard-code colours) |

The VISIONOS/IOS_PRODUCER client definitions follow ytm-rs (`src/innertube.rs`, December 2026). Update them together when YouTube changes.

## Resilience

- **Networks that cut file streams at 1 MiB** (seen by ytm-rs since November 2026): `GoogleVideoDataSource` throws `StreamCutOff`, and `PlaybackService` moves the current and following tracks to HLS, resuming at the same position. To test: `adb shell setprop debug.ytma.hls 1` (off: `0`), then restart the app.
- **Network errors during playback**: retries after 2 s, 4 s and 8 s, and right away when the network returns. Offline, it skips to the next downloaded track.
- **RAM**: in-memory image cache capped at 24 MB, 64 MB on disk; the Library loads only when its tab opens.

## Privacy

- No Google Play Services, Firebase or analytics.
- `allowBackup=false` and `data_extraction_rules` exclude everything, so no data goes to the cloud or another device.
- Login happens in a separate WebView and process; the WebView is wiped after login and its metrics are off.
- Playback is anonymous unless "High quality (Premium)" is on and the account has Premium: then each song's stream is requested with your account (YouTube sees what you play). Without Premium, or with the setting off, stream requests are not tied to your account.
- With "Save listening history" on (the default), each song played is reported to your account the way music.youtube.com does (a play ping, then listening time), so it shows in your YouTube Music history, Listen again and recommendations. Turn it off in Settings to keep plays out of the account.
- Recent searches are kept on this device (the last 15, cleared on sign-out) and listed with your account's own search history when it has one. Removing one also removes it from the account's history.
- The JavaScript solver runs in an isolated sandbox with no network or DOM; only YouTube's player script is evaluated there.
- LRCLib receives only the track title and artist.

## Known limitations

- Offline downloads use the same streams, so they may fail on networks where YouTube refuses file streams.
- Artwork of downloaded tracks lives in the image cache (64 MB) and may be gone after a long time offline.
- On networks that cut file streams at 1 MiB, downloads do not work yet (no HLS downloads).

## License

[GPL-3.0](LICENSE)
