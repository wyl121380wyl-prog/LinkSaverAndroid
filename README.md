# LinkSaver Android

**LinkSaver** 是一款面向 Android 的媒体链接解析与下载工具。用户可以粘贴平台分享文案、直接粘贴链接，或通过 Android 系统分享菜单将内容发送给 LinkSaver；应用识别链接后，在应用内展示可获取的媒体资源，并提供下载任务管理。

<p align="center">
  <a href="https://github.com/wyl121380wyl-prog/LinkSaverAndroid/releases/latest">
    <img src="https://img.shields.io/github/v/release/wyl121380wyl-prog/LinkSaverAndroid?display_name=tag&sort=semver" alt="Latest release">
  </a>
  <a href="https://github.com/wyl121380wyl-prog/LinkSaverAndroid/actions/workflows/build-apk.yml">
    <img src="https://github.com/wyl121380wyl-prog/LinkSaverAndroid/actions/workflows/build-apk.yml/badge.svg" alt="Build APK">
  </a>
  <img src="https://img.shields.io/badge/platform-Android%208.0%2B-3DDC84?logo=android&logoColor=white" alt="Android 8.0+">
  <img src="https://img.shields.io/badge/version-1.5.11-3978F6" alt="Version 1.5.11">
</p>

<p align="center">
  <a href="https://github.com/wyl121380wyl-prog/LinkSaverAndroid/releases/latest"><strong>下载最新 APK</strong></a>
  ·
  <a href="https://github.com/wyl121380wyl-prog/LinkSaverAndroid/releases">所有版本</a>
  ·
  <a href="https://github.com/wyl121380wyl-prog/LinkSaverAndroid/actions">构建记录</a>
</p>

---

## 功能概览

- **分享接收与粘贴识别**：支持 Android 分享菜单（文本分享）和应用内粘贴分享文案。
- **平台链接识别**：识别抖音、小红书、哔哩哔哩、微博、快手链接。
- **媒体资源展示**：解析成功后，在应用界面展示可用的视频、音频或图片资源；具体资源类型取决于平台内容和接口返回。
- **下载任务管理**：提供下载队列、进度、状态、通知和下载记录。
- **媒体文件管理**：下载完成后可打开文件；支持从记录中删除已保存文件，也支持单独清理失败任务记录。
- **应用内版本更新**：检查 GitHub 最新正式版，下载 APK 后交由 Android 系统安装器安装。
- **原生 Android 界面**：Jetpack Compose 构建，采用柔和渐变背景、玻璃质感顶栏与悬浮导航栏，并适配系统状态栏、手势区域和屏幕挖孔安全区。
- **液态玻璃交互按钮**：首页「粘贴链接」「识别并解析」使用单层液态玻璃材质；媒体结果区的每个资源标题、资源信息和下载按钮合并为统一蓝色区域块；下载操作按钮采用低对比度蓝色透光面、细边缘和轻微按压反馈，避免过亮白色描边造成按钮与卡片脱节。

## 平台支持说明

平台入口可识别，不代表每个平台都采用相同的解析方式。LinkSaver 按平台读取页面公开状态和该页面自身正常发出的请求，不伪造私有签名或绕过验证。当前代码中的实现区分如下：

| 平台 | 当前处理方式 | 说明 |
| --- | --- | --- |
| 抖音 | 隐藏页面请求捕获优先，原生公开接口辅助 | 原生公开详情接口可用时直接在首页展示；当接口遭遇风控拒绝、空包或页面 SSR 无作品数据时，自动切换到 APP 内 HelloTik 抖音解析页并预填原分享链接。用户点击页面自己的「解析视频」后，LinkSaver 读取该页面本次解析响应并提供原生下载选项；不伪造票据或绕过网站验证。 |
| 哔哩哔哩 | 原生解析 | 使用公开视频与图文数据接口；仅提供接口实际返回且符合当前实现支持范围的资源。 |
| 小红书 | 页面状态 / 请求捕获，HelloTik 兜底 | 优先捕获平台页面的公开 JSON / 页面状态并按平台字段提取媒体；未取得资源时再使用 HelloTik 页面兜底。 |
| 快手 | 第三方网页解析流程 | 在应用内打开 HelloTik 对应页面，实际可用性取决于第三方服务。 |
| 微博 | 第三方网页解析流程 | 当前通过第三方通用解析页面处理，未实现独立的微博原生解析器。 |

**页面捕获说明：**抖音、小红书、快手、微博优先通过隐藏 WebView 读取相应平台页面正常发出的公开请求及结构化数据，不显示访客浏览器界面。未捕获到可用媒体时，才显示 HelloTik 页面作为后备方案。**请注意：**平台页面、公开接口、短链跳转规则和第三方服务都可能变化。链接识别成功不等于一定能获取媒体文件；私密内容、已删除内容、登录/会员限制、地区限制、频率限制或平台验证都可能导致解析失败。项目不会承诺所有链接、所有清晰度或所有媒体类型始终可用。

## 使用方法

1. 从抖音、小红书、哔哩哔哩、微博或快手复制分享内容。
2. 打开 LinkSaver 粘贴分享文案，或在原平台使用系统分享菜单选择 LinkSaver。
3. 点击「识别并解析」。
4. 对于当前支持原生解析的平台，等待资源结果显示在首页；对于通过第三方网页处理的平台，按页面提示完成解析。
5. 在结果区域选择视频、音频或图片资源并开始下载。
6. 在「下载」页面查看任务进度与状态，在「媒体库」查看已保存的媒体。

如果平台分享文案包含额外说明文字，建议优先使用平台自带的「复制链接」功能，或确认文本中包含有效的 HTTPS 链接。

## 下载与安装

### 直接下载 APK

前往 [GitHub Releases](https://github.com/wyl121380wyl-prog/LinkSaverAndroid/releases/latest)，下载最新版本中的 `app-release.apk`，在 Android 设备上打开安装。

Android 8.0 及以上版本可能需要在系统设置中允许当前安装来源安装未知应用。APK 安装由 Android 系统安装器处理，用户需要自行确认。

### 应用内更新

LinkSaver 会检查 GitHub 最新正式版。发现新版本后，可在应用内下载更新包；下载完成后由系统安装器接管安装。是否允许安装未知来源应用由 Android 系统设置控制。

## 技术栈

| 模块 | 技术 |
| --- | --- |
| 应用界面 | Kotlin、Jetpack Compose、Material 3 |
| 玻璃效果 | Haze / Haze Glass |
| 网络与页面 | Kotlin 协程、HTTP(S)、Android WebView |
| 原生解析 | 抖音公开详情数据解析、哔哩哔哩公开数据解析 |
| 下载 | Android 前台服务、任务队列、MediaStore |
| 更新 | GitHub Releases API、Android DownloadManager、系统 APK 安装器 |
| 构建 | Android Gradle Plugin、Gradle、GitHub Actions |

## 构建环境

当前仓库使用以下构建配置（以项目 Gradle 文件和 GitHub Actions 工作流为准）：

- JDK 17
- Android Gradle Plugin 9.3.1
- Gradle 9.5.0
- Kotlin 2.4.21
- Android SDK Platform 37
- Android Build Tools 36.0.0
- `minSdk 26`（Android 8.0）
- `targetSdk 36`

### 使用 GitHub Actions 云构建

无需在本地安装 Android Studio：

1. 打开仓库的 [Actions](https://github.com/wyl121380wyl-prog/LinkSaverAndroid/actions) 页面。
2. 选择 **Build LinkSaver APK** 工作流。
3. 点击 **Run workflow**，等待任务完成。
4. 在成功的工作流运行记录底部下载 `LinkSaver-debug-apk` 构建产物。

正式签名 APK 由 **Publish signed LinkSaver APK** 工作流构建并发布到 GitHub Releases。签名密钥通过仓库 Actions Secrets 提供，不应提交到代码仓库。

### 本地构建

1. 安装 JDK 17、Android SDK Platform 37 和 Build Tools 36.0.0。
2. 使用 Android Studio 打开仓库根目录（其中包含 `settings.gradle.kts`）。
3. 等待 Gradle Sync 完成。
4. 在项目根目录执行：

```bash
gradle --no-daemon :app:testDebugUnitTest :app:assembleDebug
```

Debug APK 输出位置：

```text
app/build/outputs/apk/debug/app-debug.apk
```

Release 构建需要配置与 GitHub Actions 相同的签名参数。不要将 keystore、密码或签名密钥写入源码、提交到 Git，或放入公开的配置文件。

## 项目结构

```text
LinkSaverAndroid/
├── app/
│   └── src/
│       ├── main/
│       │   ├── java/com/linksaver/app/
│       │   │   ├── domain/       # 链接识别、媒体候选与领域模型
│       │   │   ├── parser/       # 平台解析逻辑及网页解析承载页
│       │   │   ├── download/     # 下载服务、队列与任务记录
│       │   │   ├── update/       # GitHub Release 更新检查
│       │   │   └── MainActivity.kt
│       │   └── res/              # 图标、主题及界面资源
│       └── test/                 # 单元测试
├── .github/workflows/            # Debug 构建、签名发布与提交历史清理
├── build.gradle.kts
└── settings.gradle.kts
```

## 测试与已知限制

- GitHub Actions 会运行单元测试并执行 APK 构建。
- 当前单元测试覆盖链接/分享文案处理、候选资源排序，以及抖音解析器的部分媒体地址提取、清晰度排序和资源元数据处理。
- 自动化构建成功只代表对应构建与测试步骤通过，不等于所有平台链接都已完成真机端到端验证。
- WebView 页面行为、第三方解析服务可用性、部分设备上的后台下载与安装流程仍可能受系统版本、厂商策略和网络环境影响。
- 浏览器专用的 `blob:` 地址、分段流或平台未公开提供的媒体资源不保证能够作为普通文件下载。
- 解析结果的清晰度、音视频组合方式、封面和图片数量由平台接口或第三方页面实际返回决定。

## 隐私与合规

- 原生解析流程会访问对应平台的公开 HTTPS 页面或数据接口。
- 使用第三方网页解析流程时，分享链接会提交给对应第三方服务处理。请先阅读该服务的隐私政策和使用条款，例如 [HelloTik 隐私政策](https://www.hellotik.app/en/privacy)。
- LinkSaver 不承诺绕过登录、会员、验证码、访问控制、反爬验证或平台的其他限制。
- 请遵守各平台服务条款、当地法律法规及内容创作者的授权要求。仅下载和使用你有权访问、保存或使用的内容；不要将本项目用于侵犯版权、隐私或其他合法权益的行为。

## 版本信息

- 当前源码版本：**1.5.9**
- Android 应用 ID：`com.linksaver.app`
- 最低 Android 版本：**Android 8.0（API 26）**
- 最新正式版与更新记录： [GitHub Releases](https://github.com/wyl121380wyl-prog/LinkSaverAndroid/releases)

---

<p align="center">
  LinkSaver Android · 分享链接，管理媒体下载
</p>
