# LinkSaver Android 1.0 — Native Android Studio Project

LinkSaver is a native Android app. The intended flow is: paste/share a complete platform share message, tap **识别并解析** once, let the app inspect the public page in the background, and automatically queue the best supported media candidate. No separate desktop service is required.

## What works in this source project

- Android share-sheet integration (`ACTION_SEND` / `text/plain`) for receiving a full share message from another app.
- Manual paste of full share text, including Chinese share copy where Chinese text is appended directly after a short URL.
- Recognition of Douyin, Xiaohongshu, Bilibili, Weibo, and Kuaishou links.
- Android share-sheet integration (`ACTION_SEND` / `text/plain`) and manual paste of full share text.
- A background, transparent Android WebView session that observes normal public page data and fetch/XHR responses. It is not presented as a visible browser page.
- A dedicated Douyin extractor for public `aweme_detail.video.bit_rate[].play_addr`, SSR `videoDetail.video.bitRateList[].playApi`, and the base `video.play_addr` fallback. It prefers the highest ranked progressive playback candidate and does not treat `download_addr` as the default source.
- Automatic download queueing after a candidate is selected; there is no separate candidate-download button in the normal paste-and-parse flow. For a Douyin `/video/` URL, the app only accepts a video candidate and will not download a poster image as a substitute.
- Candidates explicitly marked as watermarked by the platform are excluded from automatic queueing. Unknown watermark state is not treated as proof of an unwatermarked file.
- Direct HTTPS MP4/image downloads through Android `DownloadManager`, saved under `Movies/LinkSaver` or `Pictures/LinkSaver`.
- Download history, progress, status, and open-file action.

## Important limitations (read before testing)

- A platform being recognized does **not** mean every share URL can be downloaded. Each platform controls what public media data its web page returns; login walls, verification, region restrictions, and dynamic page changes can prevent media discovery.
- Douyin now has a dedicated public playback-field extractor, but the acquisition still depends on the page naturally returning the relevant response to the background WebView. If the site returns an access/verification page or an empty detail response, there may be no media to extract.
- Xiaohongshu, Bilibili, Weibo, and Kuaishou still use the generic public-page fallback in this build. They are not yet separate, fully verified platform handlers; their actual success rate must be tested by platform on real devices.
- The background WebView is hidden from the user, not eliminated internally. It is needed because some Douyin page data is available only in the browser session's own network responses.
- Direct MP4 and image files are supported. HLS/DASH segmented stream remuxing, album ZIP export, and platform-specific retry strategies are not implemented in this first native project.
- Watermark status is `UNKNOWN` unless the platform response explicitly provides a supported watermark boolean. `has_watermark=false` is only a platform metadata claim, **not a frame-by-frame visual guarantee**. If only a watermarked playback source is exposed, this build cannot manufacture an unwatermarked original. It does not erase, crop, cover, or rewrite a creator's visible watermark, and does not rewrite `/playwm/` URLs.
- Public availability is not automatically permission to redistribute. Download content only when platform terms and creator permissions allow it. For an unwatermarked original of another creator's work, use the original file provided by the creator or obtain permission and the original asset.
- The app does not ask for platform passwords, import account cookies, sign private APIs, bypass CAPTCHA/anti-bot challenges, DRM, paid access, or other platform access controls.

## Cloud APK build (no local Android Studio required)

A ready-to-run GitHub Actions workflow is included at `.github/workflows/build-apk.yml`. It builds the debug APK on a GitHub-hosted runner using JDK 17, Android SDK 36, and Gradle 8.13, then publishes `LinkSaver-debug-apk` as a workflow artifact.

## Build requirements

- Windows 11 (instructions below), macOS, or Linux
- Android Studio
- JDK 17
- Android SDK Platform 36 and Build Tools installed in SDK Manager
- Internet access on first build to download Gradle and AndroidX dependencies

Pinned build stack:

- Android Gradle Plugin 8.12.2
- Gradle 8.13
- Kotlin 2.2.21
- Compose BOM 2026.09.00
- AndroidX WebKit 1.17.1
- Activity Compose 1.13.0
- `minSdk 26`, `targetSdk 36`

AGP 8.12 is compatible with API 36 and requires JDK 17 / Gradle 8.13. AndroidX WebKit feature availability also depends on the installed Android System WebView provider; the resolver has a page-snapshot fallback if document-start scripting or WebMessageListener is not available.

## Windows 11 setup

1. Extract the project folder to a normal path such as `D:\LinkSaverAndroidNative`.
2. Run `prepare-project.bat` once. It downloads Gradle 8.13 if it is not already cached and generates the standard Gradle Wrapper files.
3. Open the extracted project folder (the folder containing `settings.gradle.kts`) in Android Studio.
4. Set Gradle JDK to JDK 17 if prompted.
5. In SDK Manager, install Android SDK Platform 36 and the matching Build Tools.
6. Wait for Gradle Sync.
7. Connect an Android phone with USB debugging enabled, or start an emulator, then press **Run**.
8. To build a debug APK, run `build-apk.bat`. The APK is written to `app\build\outputs\apk\debug\app-debug.apk`.

## How to use on Android

1. Copy the full share text in Douyin or another supported platform, or use its Share menu and select LinkSaver.
2. Paste the complete share text in LinkSaver.
3. Tap **识别并解析** once. The app resolves the link and inspects public page data in the background; no visible guest-browser screen should appear.
4. When a supported media URL is found, LinkSaver automatically chooses a candidate and adds it to the download queue.
5. Open the **下载** or **媒体库** tab to view progress and completed files.

A candidate with watermark state `UNKNOWN` may still contain a visible watermark. The app does not promise a watermark-free result unless the platform itself provides trustworthy metadata; metadata alone is not a visual proof.

## Current validation status

- Android Gradle unit tests and APK assembly run in GitHub Actions.
- Unit tests cover URL/share-text handling, candidate ranking, and the dedicated Douyin parser's playback-address extraction, bitrate ranking, watermark metadata, and segmented-stream rejection.
- Android WebView capture and DownloadManager behavior still require real-device validation. A successful build does not prove that every current platform page returns media data or that a selected file is visually watermark-free.
