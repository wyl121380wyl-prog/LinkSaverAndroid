# LinkSaver parser research and implementation notes

Research date: 2026-12-25

This is a representative review of active/open-source implementations and their public documentation/source files. It is not a claim that every GitHub project or every downloader has been exhaustively audited. The notes below describe design patterns, not copied source code.

## Projects reviewed

### Douyin-focused extractors

- `qianzhu123/douyin-downloader`
  - Repository: https://github.com/qianzhu123/douyin-downloader
  - Its documented design accepts share text and short/full Douyin links.
  - The inspected parser first reads SSR page state such as `SSR_RENDER_DATA.app.videoDetail`, then falls back to the page's aweme detail response when SSR data is absent.
  - For a normal video, it reads progressive variants from `video.bitRateList` / `video.bit_rate`, ranks by quality/bitrate and obtains playback URLs from `playApi` / `play_addr`.
  - It treats image notes and mixed Slides content as different content types; it does not assume every post is a single MP4.
  - The repository's root `LICENSE` file was not present at the inspected path, so this project is used as a technical reference only; no source code was copied.

- `xiaoke949/douyin-guest-dl`
  - Repository: https://github.com/xiaoke949/douyin-guest-dl
  - License: MIT (as stated in its LICENSE file).
  - Its documented flow is a headless browser session, capture of the page's own `aweme/v1/web/aweme/detail` response, extraction of `aweme_detail.video.bit_rate[].play_addr.url_list`, descending bitrate selection, and download through the same browser context with a referer.
  - It accepts full share text, a short link, a canonical video URL, or a numeric video ID.
  - It explicitly notes that network location and changing page behavior affect success. Its README says the approach works best from mainland-China networks; this is not a reliability guarantee for users elsewhere.

### Android downloaders and generic site engines

- `pabitra-senpai/Nexbyte`
  - Repository: https://github.com/pabitra-senpai/Nexbyte
  - License: GPL-3.0.
  - Android app architecture: site-specific handlers in a registry, generic handler as the final fallback, on-device yt-dlp engine bridge, and a native background download service with progress events.
  - Its README documents paste/share, background downloads and a platform list. The listed supported-site table includes Bilibili and TikTok, but does not list Chinese Douyin.
  - This is a useful architectural reference for separating URL normalization, site-specific extraction and download execution.

- `deniscerri/ytdlnis`
  - Repository: https://github.com/deniscerri/ytdlnis
  - License: GPL-3.0.
  - Its README documents Android share-to-download, quick-download, a queue, background processing, retry handling and yt-dlp updates.
  - The share flow is close to the intended LinkSaver UX. Its quick mode can enqueue immediately; normal mode may show a download card before starting.
  - Its getting-started guide describes paste/search, Android share-sheet and clipboard entry points, then a download queue/notification for progress.

- `JunkFood02/Seal` and `yausername/dvd`
  - Repositories: https://github.com/JunkFood02/Seal and https://github.com/yausername/dvd
  - Both describe Android downloaders built around yt-dlp / youtubedl-android; Seal's repository is GPL-3.0.
  - They demonstrate that an embedded media-extraction engine plus native download orchestration is a mature general Android pattern.

- `yt-dlp/yt-dlp`
  - Repository: https://github.com/yt-dlp/yt-dlp
  - The current extractor tree contains dedicated modules for Bilibili, Xiaohongshu, Weibo and TikTok/Douyin-related handling. There is no separate Kuaishou extractor file in the inspected tree.
  - The Douyin path attempts the public web aweme detail endpoint. Issue https://github.com/yt-dlp/yt-dlp/issues/17055 (opened 2026-06-24) reports cases where the endpoint returns an empty response, even when cookies exist; the discussion points to observing the page's own response/media source as a fallback.
  - Therefore, adding yt-dlp alone would not make Douyin parsing reliable. Its maintained extractors may still be useful for other platforms, but the bundled Android wrapper/engine has GPL-3.0 licensing and increases application size and maintenance obligations.

## Conclusions

1. The user-facing workflow should be paste/share -> one tap -> background resolve -> result card with actual work metadata and available media variants. The user then selects the desired file. A visible intermediate browser window is not necessary UX.
2. Link parsing should be separated from downloading. The parser returns structured candidates and diagnostics; the UI groups those by video quality, public audio tracks and images; the download repository handles the selected file.
3. Platforms should ultimately have dedicated handlers (URL normalization, response parsing, media-kind handling, request headers), with a generic fallback only for sites without a verified handler.
4. For Douyin, parsing should prefer actual playback variants from `video.bit_rate[].play_addr` or SSR `video.bitRateList[].playApi`, ranked by resolution/bitrate, rather than indiscriminately treating any URL or `download_addr` as the source.
5. A URL field or a path that looks like a playback URL does not prove that the media is unwatermarked. If the platform explicitly marks a resource as watermarked, LinkSaver should not offer it as a watermark-free option. If the status is unknown, the UI must say so. The app must not erase, crop, mask or replace creator attribution.
6. “省流 / 小体积” currently means choosing a lower-bitrate source the platform actually returned. It is not a transcoding/compression operation. “Audio” currently means a separately exposed public music/audio URL; complete demuxing of the mixed audio track from arbitrary downloaded video is not implemented.
7. No single project guarantees that every Douyin link, image note, private post, region-limited post or verification-gated post is downloadable. The public page must actually expose an accessible media source.

## Changes made in this revision

- Replaced the visible guest-browser UI with a transparent background WebView activity. The WebView still runs internally to capture public page responses, but the user should remain on the LinkSaver screen.
- Added a dedicated Kotlin Douyin media extractor for aweme detail / SSR playback fields, including bitrate variants, URL-list and array-style address shapes.
- Excluded `download_addr` from the default Douyin candidate pool. This is a source-selection policy, not a watermark-removal method.
- Changed the resolver result contract to return title, author, cover URL and duration where the public work JSON exposes them.
- Added a result card with cover preview, available video quality variants, separately exposed audio candidates, image options and per-item download actions.
- Added an optional Coil image loader to show the work cover returned by the public data.
- Added audio media MIME types and saves audio files under Music/LinkSaver.
- Added unit tests for bitrate selection, SSR playback data, object/array URL shapes, work metadata, public audio URLs, explicit/unknown watermark metadata and segmented-stream rejection.
- Added a JVM test dependency on the real `org.json` implementation because Android SDK JSON classes are stubs in local JVM unit tests.

## Remaining work / validation

- This first revision still obtains page response data from an internal Android WebView. It removes the visible navigation but is not a native HTTP-only extractor.
- Only Douyin has a dedicated extractor in this revision. Xiaohongshu, Bilibili, Weibo and Kuaishou still use the generic public-page fallback and need individual handlers.
- The current direct downloader supports progressive HTTPS media files. HLS/DASH remuxing, image-album ZIP export, mixed Slides export, video transcoding/compression and demuxing the full mixed audio track remain future work.
- Build success and unit tests do not prove live page extraction. The exact user-supplied share text and a real Android device/network are required to verify the complete end-to-end flow.
- A platform metadata flag such as `has_watermark=false` is not a frame-by-frame visual check. A resource whose status is `UNKNOWN` may still show a watermark after download.
