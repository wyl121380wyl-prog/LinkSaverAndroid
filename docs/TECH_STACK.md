# Android technology choices and official references

- Receiving shared links: Android Sharesheet / `ACTION_SEND` with `text/plain` intent filters. Official guide: https://developer.android.com/develop/ui/compose/sharing/receive
- Public-page browser parsing: Android `WebView` and AndroidX WebKit. `WebViewCompat.addDocumentStartJavaScript` is guarded by `WebViewFeature.DOCUMENT_START_SCRIPT`; WebMessageListener is origin-scoped. Official reference: https://developer.android.com/reference/androidx/webkit/WebViewCompat
- Page resource observation: `WebViewClient.shouldInterceptRequest` observes requests but does not expose response bodies automatically. LinkSaver separately instruments page fetch/XHR in the document context and reads DOM/runtime state. Official reference: https://developer.android.com/reference/android/webkit/WebViewClient
- Background file downloads: Android `DownloadManager` manages long-running HTTP downloads and retries after connectivity changes/reboots. Official reference: https://developer.android.com/reference/android/app/DownloadManager
- Public media folders: `DownloadManager.Request.setDestinationInExternalPublicDir` supports public `Pictures`, `Movies`, and `Downloads` locations on modern Android without broad storage permission. Official reference: https://developer.android.com/reference/android/app/DownloadManager.Request
- Compose dependency management: official BOM guidance: https://developer.android.com/develop/ui/compose/bom
- Build compatibility: AGP 8.12 uses Gradle 8.13, JDK 17, and supports through API 36. Official release notes: https://developer.android.com/build/releases/agp-8-12-0-release-notes

The Android app uses the device Android System WebView rather than bundling desktop Node.js / Playwright. One common anonymous public-page resolver attempts all five recognized platforms. Android WebView is not identical to Chrome desktop, so actual platform responses must be tested on a physical Android device.
