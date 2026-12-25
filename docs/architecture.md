# LinkSaver Android Native Architecture

## Runtime path

`ACTION_SEND text/plain` or clipboard paste -> `LinkAnalyzer` -> platform routing -> common anonymous `GuestWebResolverActivity` for the five recognized platforms -> page-runtime data capture -> `CandidateExtractor` -> `CandidateRanking` -> `DownloadRepository` -> Android `DownloadManager`.

## Why the Android implementation does not use the desktop Playwright service

The existing V4.1 desktop version depends on Node.js and Playwright. Shipping Node.js and a full desktop browser runtime inside an Android app would make packaging, startup, security updates and app size unnecessarily complicated. The native Android implementation instead uses the device's installed Android System WebView, with AndroidX WebKit for document-start script injection and origin-scoped WebMessageListener where supported.

The parser loads only recognized platform domains. It opens a new resolver WebView session, clears WebView cookies before parsing, does not present login UI, and does not import account credentials. A platform verification/login gate is treated as a stop condition.

## Browser data capture

The document-start script captures only content naturally available to the public page:

- page globals: `SSR_RENDER_DATA`, `__SSR_RENDER_DATA__`, `__UNIVERSAL_DATA_FOR_REHYDRATION__`, `RENDER_DATA`, `_ROUTER_DATA`, `_SSR_DATA`, `__NEXT_DATA__`, `__INITIAL_STATE__`, `__INITIAL_SSR_STATE__`, `__NUXT__`;
- normal page fetch/XHR JSON or text responses whose URL appears related to public item/detail/video/status/playurl data;
- video element current source and dimensions;
- image element URLs;
- performance resource URLs with recognizable image/video file extensions.

It does not synthesize private API signatures, replay signed internal endpoints, forge device fingerprints, defeat CAPTCHA, or remove watermarks.

## Candidate model

`MediaCandidate` preserves:

- URL and media kind;
- source field name;
- width / height / short-side resolution;
- bitrate / FPS / codec;
- audio state where present;
- watermark state (`PLATFORM_MARKED_CLEAR`, `UNKNOWN`, `PLATFORM_MARKED_WATERMARKED`);
- referring public page URL.

Watermark state is only authoritative when explicitly returned by the platform. `UNKNOWN` must not be displayed as “no watermark”. Candidate ranking is deterministic and keeps watermark status as the primary group key, with quality metrics used within each group.

## Download path

The user selects a candidate, which is passed to Android `DownloadManager`. Videos are saved under `Movies/LinkSaver`; images are saved under `Pictures/LinkSaver`. The system DownloadManager handles background execution, connectivity retry and notifications. No storage-wide permission is requested for these public media folders on modern Android versions.

## Limitations

- Android WebView is not identical to Chrome desktop and may receive different platform responses.
- Platform page structures change frequently.
- A public page may not expose a direct media file URL.
- Media URL candidates may expire.
- A media URL alone does not guarantee that the returned file is unwatermarked.
- Only Douyin has a dedicated share-page parser in this version. The other four platforms are recognized and can download direct media URLs but need their own adapters.
- HLS/DASH muxing, multipart video/audio merge, and complete album export are not implemented in this preview.
