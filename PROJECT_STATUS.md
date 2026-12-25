# LinkSaver Android 1.0 project status

## Implemented
- Native Kotlin + Jetpack Compose app shell with Home / Downloads / Library / Settings tabs.
- Android share receiving via `ACTION_SEND` / `text/plain` and manual clipboard paste.
- Full share-message URL extraction and recognition for Douyin, Xiaohongshu, Bilibili, Weibo, and Kuaishou.
- One common anonymous WebView public-page resolver attempted for all five recognized platforms.
- Runtime capture of public fetch/XHR JSON responses, common SSR globals including `SSR_RENDER_DATA`, JSON-LD, OG metadata, DOM video/image tags, and performance resource URLs.
- More extensive common Douyin response parsing for video addresses, bitrate entries, and image arrays.
- Normalized image/video candidate data and explicit-only platform watermark-metadata.
- Android DownloadManager direct HTTPS image/video download, anonymous page cookie/referer propagation, download history and progress.
- Local public-media destinations: `Movies/LinkSaver` and `Pictures/LinkSaver`.

## Not yet verified / not implemented
- No APK was built in this environment because Android SDK / Android Gradle toolchain is absent.
- No real-device end-to-end run against the user's Douyin link has been performed.
- The five platforms are not five verified dedicated extractors. They share a best-effort public-page resolver; platform-specific structured-data handlers and regression fixtures remain to be developed.
- HLS/DASH download and audio/video remuxing are not implemented.
- No universal watermark-free guarantee. The app preserves creator attribution and does not remove/cover/rewrite third-party watermarks. It prefers an alternative only when platform data explicitly identifies an allowed clear variant; metadata alone is not visual proof.

## Static validation completed in this workspace
- Kotlin domain sources compiled with local `kotlinc` and Android JSON API stubs.
- Share text / URL extraction and candidate ranking smoke checks passed.
- Manifest and resource XML parse checks passed.
- Batch scripts use ASCII-safe content and CRLF line endings.
