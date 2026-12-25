# LinkSaver Android source validation report

Run date: 2026-12-25

## Passed checks in the available workspace

- `LinkAnalyzer.kt` and `MediaCandidate.kt` compile with the installed Kotlin compiler (1.9.0) using a minimal local `org.json` API stub for type checking.
- URL smoke tests pass for a Douyin share message with Chinese text directly appended to the short URL, plus Xiaohongshu, Bilibili, Weibo, Kuaishou and direct MP4 links.
- Media candidate smoke tests pass for watermark ranking, portrait short-side resolution, MIME query detection, and rejecting HLS `.m3u8` as a direct MP4 download.
- JavaScript capture and fallback scripts extracted from the Kotlin resolver both pass `node --check`.
- Android manifest and XML resources parse successfully.
- Windows `.bat` launch/build scripts contain ASCII-only command text and CRLF line endings.
- ZIP archive integrity check passes after packaging.

## Not run / cannot be claimed as passed

- A complete Android Gradle build and APK assembly: Android SDK / Android Gradle toolchain is not installed in this workspace.
- Runtime compilation of Compose, WebView and DownloadManager code against an Android SDK.
- Installation or execution on a physical Android device.
- End-to-end parsing/downloading of the user's real Douyin share link or links from the other four platforms.
- Proof that any third-party public post has an unwatermarked source variant. Watermark metadata remains unknown unless the page explicitly provides a supported boolean; no visual watermark removal is performed.

The archive is an Android Studio source project, not a prebuilt APK. Follow `prepare-project.bat`, then sync/build in Android Studio with JDK 17 and Android SDK Platform 36.
