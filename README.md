# LinkSaver Android — HelloTik WebView integration

LinkSaver is an Android wrapper around HelloTik's own parsing page. The native app receives or accepts a shared URL, opens the matching HelloTik page inside the app, pre-fills the URL, and lets the user press HelloTik's real **解析视频** button. The page renders its own quality/image/audio options. When a direct media download is initiated, LinkSaver's built-in foreground download service handles the transfer.

## What works in this source project

- Android share-sheet integration (`ACTION_SEND` / `text/plain`) and manual paste of full share text.
- URL recognition for Douyin, Xiaohongshu, Bilibili, Weibo and Kuaishou. Dedicated HelloTik page routes are currently used only for Douyin, Rednote and Kuaishou; Bilibili and Weibo fall back to HelloTik's general page.
- An in-app, visible Android WebView loads the real HelloTik page. The share URL is prefilled where the page input is discoverable; the user performs the site's normal parse action.
- After the user manually presses HelloTik's Parse button, LinkSaver observes the page's same-origin `/api/parse` fetch/XHR response and extracts HTTPS entries from the community-documented `videos`, `video_fullinfo` and `pics` result groups. The app does not issue that request itself, invent a ticket, simulate anti-bot tokens, or bypass verification.
- Extracted direct media URLs are displayed in a native download panel. Requests use the HelloTik root page as Referer and the active WebView User-Agent. Cookies are sent only when they belong to the actual media host.
- The embedded page's own download actions are also handed to Android `DownloadManager` where they expose a direct HTTPS URL. Browser-only `blob:` downloads are not yet supported.
- Download history, progress, status and open-file action.

## Important limitations (read before testing)

- Platform links are submitted to HelloTik for processing. Review its [privacy policy](https://www.hellotik.app/en/privacy) and terms before using the service; LinkSaver itself does not operate HelloTik's parser backend.
- HelloTik's website and undocumented response/download behavior may change. The app embeds the real page instead of depending on a copied private API contract.
- A community workflow review reports that HelloTik expects a user to click its visible parse button and that its parser response includes fields such as `videos`, `video_fullinfo` and `pics`. LinkSaver watches the response to the page's own request; this is community-documented behavior, not an official API specification. If HelloTik changes its endpoint or response schema, native extraction may stop working.
- LinkSaver's built-in downloader handles direct HTTPS media downloads. If a page uses a browser-only `blob:` URL or another transfer mechanism that does not trigger WebView's DownloadListener, that particular download may still need a dedicated bridge.
- Route availability varies by platform. Douyin, Rednote, Bilibili and Kuaishou have corresponding pages in the current app; Weibo currently falls back to HelloTik's general page. This has not been verified end-to-end on every platform.
- HelloTik may reject expired/private links, rate-limit repeated parsing, or require a visible user action. LinkSaver does not bypass CAPTCHA, access controls or anti-bot challenges.
- Download content only when platform terms and creator permissions allow it. LinkSaver does not erase creator attribution or claim every returned file is watermark-free.
- The repository currently has no confirmed copy of HelloTik's official launcher icon asset. The launcher icon should not be presented as the site's official mark until that original asset is added.

## Cloud APK build (no local Android Studio required)

A ready-to-run GitHub Actions workflow is included at `.github/workflows/build-apk.yml`. It builds the debug APK on a GitHub-hosted runner using JDK 17, Android SDK 36, and Gradle 9.5.0, then publishes `LinkSaver-debug-apk` as a workflow artifact.

## Build requirements

- Windows 11 (instructions below), macOS, or Linux
- Android Studio
- JDK 17
- Android SDK Platform 37.0 and Build Tools 36.0.0 installed in SDK Manager
- Internet access on first build to download Gradle and AndroidX dependencies

Pinned build stack:

- Android Gradle Plugin 9.3.1
- Gradle 9.5.0
- Kotlin 2.4.21
- Compose BOM 2026.09.00
- AndroidX WebKit 1.17.1
- Activity Compose 1.13.0
- `minSdk 26`, `targetSdk 36`

AGP 8.12 is compatible with API 36 and requires JDK 17 / Gradle 9.5.0. AndroidX WebKit feature availability also depends on the installed Android System WebView provider; the resolver has a page-snapshot fallback if document-start scripting or WebMessageListener is not available.

## Windows 11 setup

1. Extract the project folder to a normal path such as `D:\LinkSaverAndroidNative`.
2. Run `prepare-project.bat` once. It downloads Gradle 9.5.0 if it is not already cached and generates the standard Gradle Wrapper files.
3. Open the extracted project folder (the folder containing `settings.gradle.kts`) in Android Studio.
4. Set Gradle JDK to JDK 17 if prompted.
5. In SDK Manager, install Android SDK Platform 37.0 and the matching Build Tools.
6. Wait for Gradle Sync.
7. Connect an Android phone with USB debugging enabled, or start an emulator, then press **Run**.
8. To build a debug APK, run `build-apk.bat`. The APK is written to `app\build\outputs\apk\debug\app-debug.apk`.

## How to use on Android

1. Copy a share link in Douyin or another supported platform, or share the text to LinkSaver.
2. Tap **识别并解析**. LinkSaver opens the matching HelloTik page in an in-app WebView and attempts to fill the link automatically.
3. Press HelloTik's own **解析视频** button. If the field is not filled, paste the link into the page manually.
4. Wait for HelloTik to show its actual result and select the quality/audio/image option it offers.
5. Tap that page's download action. Direct HTTPS files are handed to LinkSaver's built-in download engine and appear in LinkSaver's **下载** tab.

## Current validation status

- Android Gradle unit tests and APK assembly run in GitHub Actions.
- Unit tests cover URL/share-text handling, candidate ranking, and the dedicated Douyin parser's playback-address extraction, bitrate ranking, work metadata, public audio-track handling, watermark metadata, and segmented-stream rejection.
- Android WebView capture and DownloadManager behavior still require real-device validation. A successful build does not prove that every current platform page returns media data or that a selected file is visually watermark-free.


## GitHub Releases update

Version 1.3.2 checks the repository's latest stable GitHub Release when the app starts and provides a manual check in Settings. When a newer release is found, LinkSaver offers to download its APK through Android DownloadManager. Installation is always handed to Android's package installer and requires the user's confirmation. On Android 8.0 and later, the user may first need to allow LinkSaver to install unknown apps in system settings.


## 1.3.3 changes

- Replaced Android DownloadManager media transfers with LinkSaver's own foreground download service, task queue, persistent progress, and notification.
- On Android 10 and later, video, image, and audio files are published to the matching MediaStore collection under a LinkSaver folder. On older Android versions, files are stored in LinkSaver's app-specific Download folder.
- Kept Android's system package installer for app updates; system confirmation is required for installing APK updates.
- Refreshed the adaptive launcher icon and increased input/placeholder/button text contrast.


## 1.3.4 changes

- Adopted a blue-to-violet LN link/download identity generated for LinkSaver; removed the previous whale mark.
- Added a frosted-glass header, floating navigation bar, and glass-style paste/parse actions.
- Added native Bilibili video parsing through public view/playurl endpoints with WBI signing, plus image extraction for Bilibili opus/dynamic posts.
- Bilibili video output uses a single-file MP4 URL when the public endpoint provides one. Only API-exposed qualities are offered; login/会员-only or multi-segment streams are not bypassed or misrepresented as complete files.


## 1.3.5 visual update

- Replaced the decorative translucent top bar and bottom dock with Haze Glass 2.2.0 surfaces. The floating glass samples the app's scrolling content and applies refraction, depth blur, rim lighting, specular highlights, and a regular material tuned for readable controls.
- Added a spring-driven sliding selection lens, icon lift/scale/tint transitions, and animated cross-fades/slides between the four main sections.
- Enabled edge-to-edge layout with Android safe-drawing and display-cutout insets for the camera cutout, status bar, navigation gesture area, and horizontal safe areas.
- Constrained content and navigation width on large screens, and added bottom scroll clearance for the floating dock.
- Kept a portable Haze source fallback instead of requiring the Android 17 experimental native Backdrop path. The actual amount of hardware blur/refraction depends on Android version and device capability.


## 1.3.5 build toolchain note

- Haze Glass 2.2.0 requires Android API 37 metadata. The build toolchain is therefore upgraded to AGP 9.3.1, Gradle 9.5.0, Kotlin 2.4.21, and compileSdk 37.
- This is a build-time SDK upgrade only. The app keeps minSdk 26 and targetSdk 36, so existing supported Android 8+ devices remain eligible for installation and Android 16 behavior is not opted into by this change.
- GitHub Actions installs Android SDK Platform 37 and Build Tools 36.0.0.
