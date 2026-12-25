# LinkSaver Android 1.0 — Native Android Studio Project

LinkSaver is now a native Android app project. The phone handles share receiving, URL parsing, public-page inspection, media candidate selection, and file downloads. **No Windows Node.js service is required when the app is running.**

## What works in this source project

- Android share-sheet integration (`ACTION_SEND` / `text/plain`) for receiving a full share message from another app.
- Manual paste of full share text, including Chinese share copy where Chinese text is appended directly after a short URL.
- Recognition of Douyin, Xiaohongshu, Bilibili, Weibo, and Kuaishou links.
- A common anonymous Android WebView resolver that attempts to inspect the public page for each recognized platform. It uses a temporary WebView state, clears cookies/storage before each visit, and observes normal page metadata, JSON-LD, DOM media, runtime data objects, fetch/XHR JSON responses, and public media URLs.
- Douyin-oriented extraction of common public response shapes such as `SSR_RENDER_DATA`, `__UNIVERSAL_DATA_FOR_REHYDRATION__`, `RENDER_DATA`, `play_addr`, `bit_rate`, image arrays, posters, and video tags.
- Media candidate details: source field, image/video type, dimensions, bitrate, FPS, codec, audio flag, referer, and explicit watermark metadata when the page actually supplies it.
- Candidate ranking: an explicit platform `has_watermark=false` flag ranks before unknown, which ranks before explicitly marked watermark. Quality then sorts by resolution, audio, bitrate, frame rate, and codec.
- Direct HTTPS MP4/image downloads and discovered direct media URLs through Android `DownloadManager`, saved under `Movies/LinkSaver` or `Pictures/LinkSaver`.
- Download history, progress, status, and open-file action.

## Important limitations (read before testing)

- A platform being recognized does **not** mean every share URL can be downloaded. Each platform controls what public media data its web page returns; login walls, verification, region restrictions, and dynamic page changes can prevent media discovery.
- The common page resolver is best-effort for all five platforms; it is not five fully verified platform-specific download adapters. Douyin has the most extensive response-shape handling. The other four may only yield public metadata, DOM resources, or direct media URLs depending on the page.
- Direct MP4 and image files are supported. HLS/DASH segmented stream remuxing, album ZIP export, and platform-specific retry strategies are not implemented in this first native project.
- Watermark status is `UNKNOWN` unless the platform response explicitly provides a supported watermark boolean. `has_watermark=false` is a platform metadata claim, **not a frame-by-frame visual guarantee**. The app does not erase, crop, cover, or rewrite a creator's visible watermark, and does not replace `/playwm/` with `/play/`. If a public post only exposes watermarked media, the app will download that public resource as-is or report that no allowed alternative was found.
- Public availability is not automatically permission to redistribute. Download content only when platform terms and creator permissions allow it. For an unwatermarked original of another creator's work, use the original file provided by the creator or obtain permission and the original asset.
- The app does not ask for platform passwords, import account cookies, sign private APIs, bypass CAPTCHA/anti-bot challenges, DRM, paid access, or other platform access controls.

## Cloud APK build (no local Android Studio required)

A ready-to-run GitHub Actions workflow is included at `.github/workflows/build-apk.yml`. See `CLOUD_BUILD_README.md`. It builds the debug APK on a GitHub-hosted runner using JDK 17, Android SDK 36, and Gradle 8.13, then publishes `LinkSaver-debug-apk` as a downloadable workflow artifact. A GitHub repository is required; the account connected for this task currently has no repositories, so create an empty private repository first and grant the connected GitHub integration access.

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

1. Open Douyin or another supported platform.
2. Use Share and select LinkSaver, or copy the share text and paste it into LinkSaver.
3. Tap **识别并解析**. The resolver opens the public page in an anonymous temporary WebView session.
4. Review the media candidates. Check the watermark state and media details; `UNKNOWN` does not mean watermark-free.
5. Tap **下载此资源**. Android DownloadManager saves the file in the public Movies/Pictures LinkSaver folder and displays download progress/notification when notifications are allowed.
6. Open the **下载** or **媒体库** tab to view tasks and completed files.

## Current validation status

- Pure Kotlin URL analyzer compiled with the available Kotlin compiler.
- Domain smoke checks passed for share-text extraction, Chinese suffix trimming, platform recognition, direct MP4 detection, candidate ordering, portrait resolution labels, and MIME/extension handling.
- Android manifest/resource XML is parseable.
- The complete Android Gradle build and on-device WebView parsing have **not** been run in this environment because Android SDK / Android Gradle toolchain is not installed here. A real-device test is required before treating any platform parser as production-reliable.
