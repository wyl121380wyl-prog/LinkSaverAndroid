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

## Current integration decision

The previous native resolver was not HelloTik. It loaded platform pages in a hidden WebView, scraped a limited set of public JSON/DOM fields, then sent a guessed media URL to DownloadManager. This was not equivalent to HelloTik's parsing workflow and could fail even when the UI displayed a candidate.

The current implementation embeds HelloTik's real parser page inside Android and observes only the response to its user-triggered parse request:

1. LinkSaver normalizes the shared URL and opens the HelloTik route for the platform.
2. The URL is prefilled where the website input can be identified.
3. The user presses HelloTik's visible parse button. LinkSaver does not issue an undocumented API request or fabricate anti-bot state.
4. The HelloTik page displays the results and its own available quality/image/audio options.
5. After that user action, LinkSaver observes the same-origin `/api/parse` fetch/XHR response and extracts candidate URLs from the documented `videos`, `video_fullinfo` and `pics` structures.
6. The native result panel offers those direct HTTPS candidates; Android DownloadManager requests them with `Referer: https://www.hellotik.app/` and the active WebView User-Agent. Cookies are sent only for the actual media host.
7. The site's own download events are also handed to Android DownloadManager when they expose direct HTTPS URLs. Browser-only `blob:` URLs and segmented HLS/DASH streams are not implemented.

A community workflow review published 2026-11-19 reports the HelloTik parser endpoint path `/api/parse`, result fields including `videos`, `video_fullinfo` and `pics`, and the need for the user to click the visible parse button. The same review reports downloading with `Referer: https://www.hellotik.app/`. This is a community description, not an official API specification. The app intentionally relies on the first-party page instead of hardcoding that private response schema.

## Remaining work / validation

- This first revision still obtains page response data from an internal Android WebView. It removes the visible navigation but is not a native HTTP-only extractor.
- Only Douyin has a dedicated extractor in this revision. Xiaohongshu, Bilibili, Weibo and Kuaishou still use the generic public-page fallback and need individual handlers.
- The current direct downloader supports progressive HTTPS media files. HLS/DASH remuxing, image-album ZIP export, mixed Slides export, video transcoding/compression and demuxing the full mixed audio track remain future work.
- Build success and unit tests do not prove live page extraction. The exact user-supplied share text and a real Android device/network are required to verify the complete end-to-end flow.
- A platform metadata flag such as `has_watermark=false` is not a frame-by-frame visual check. A resource whose status is `UNKNOWN` may still show a watermark after download.
