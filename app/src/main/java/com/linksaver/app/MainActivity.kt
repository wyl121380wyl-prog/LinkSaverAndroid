package com.linksaver.app

import android.app.Activity
import android.app.DownloadManager
import android.content.ClipboardManager
import android.net.Uri
import android.provider.Settings
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Build
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.hazeGlass
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.linksaver.app.domain.LinkAnalyzer
import com.linksaver.app.domain.LinkType
import com.linksaver.app.domain.MediaCandidate
import com.linksaver.app.domain.MediaKind
import com.linksaver.app.domain.Platform
import com.linksaver.app.domain.WatermarkStatus
import com.linksaver.app.download.DownloadRepository
import com.linksaver.app.download.retainExistingCandidateTaskIds
import com.linksaver.app.parser.BilibiliNativeParser
import com.linksaver.app.parser.DouyinNativeParser
import com.linksaver.app.parser.HelloTikWebActivity
import com.linksaver.app.parser.PlatformWebResolverActivity
import org.json.JSONArray
import org.json.JSONObject
import com.linksaver.app.update.AppReleaseInfo
import com.linksaver.app.update.AppUpdateManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

private val Forest = Color(0xFF3978F6)
private val Ink = Color(0xFF1D2745)
private val Muted = Color(0xFF65718D)
private val Page = Color(0xFFF0F4FF)
private val GlassPurple = Color(0xFF7062E9)
private val GlassBlue = Color(0xFF2D80F5)

class MainActivity : ComponentActivity() {
    private var sharedText by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Keep the system status bar transparent so the in-app glass fade remains visible behind its icons.
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
        sharedText = extractIncomingText(intent)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 8101)
        }
        setContent {
            MaterialTheme(
                colorScheme = MaterialTheme.colorScheme.copy(
                    primary = Forest,
                    secondary = GlassPurple,
                    background = Page,
                    surface = Color.White
                )
            ) {
                LinkSaverApp(sharedText = sharedText)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        sharedText = extractIncomingText(intent)
    }

    private fun extractIncomingText(intent: Intent?): String {
        if (intent == null) return ""
        val shared = when (intent.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_VIEW -> intent.dataString
            else -> null
        }
        val clip = intent.clipData?.getItemAt(0)?.coerceToText(this)?.toString()
        return shared?.takeIf { it.isNotBlank() } ?: clip.orEmpty()
    }
}

@Composable
private fun IconSprite(
    index: Int,
    modifier: Modifier = Modifier,
    tint: Color? = null
) {
    val iconRes = when (index) {
        0 -> R.drawable.ic_platform_douyin
        1 -> R.drawable.ic_platform_xiaohongshu
        2 -> R.drawable.ic_platform_bilibili
        3 -> R.drawable.ic_platform_kuaishou
        4 -> R.drawable.ic_platform_weibo
        5 -> R.drawable.ic_action_download
        6 -> R.drawable.ic_action_play
        7 -> R.drawable.ic_action_image
        8 -> R.drawable.ic_action_delete
        17 -> R.drawable.ic_nav_home
        18 -> R.drawable.ic_nav_download
        19 -> R.drawable.ic_nav_library
        else -> R.drawable.ic_nav_settings
    }
    androidx.compose.material3.Icon(
        painter = painterResource(iconRes),
        contentDescription = null,
        modifier = modifier,
        tint = tint ?: Color.Unspecified
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LinkSaverApp(sharedText: String) {
    val context = LocalContext.current
    val hazeState = rememberHazeState()
    val homeListState = rememberLazyListState()
    val downloadsListState = rememberLazyListState()
    val libraryListState = rememberLazyListState()
    val settingsScrollState = rememberScrollState()
    val downloads = remember { DownloadRepository(context.applicationContext) }
    val updateManager = remember { AppUpdateManager(context.applicationContext) }
    val initialDownloadId = remember {
        updateManager.clearPendingIfInstalled()
        updateManager.pendingDownloadId()
    }
    var updateDownloadId by remember { mutableStateOf(initialDownloadId) }
    var latestRelease by remember { mutableStateOf<AppReleaseInfo?>(null) }
    var updateMessage by rememberSaveable { mutableStateOf("启动时自动检查 GitHub 最新正式版。") }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var showUpdatePrompt by remember { mutableStateOf(false) }
    var showInstallPrompt by remember { mutableStateOf(false) }
    var input by rememberSaveable { mutableStateOf(sharedText) }
    var status by rememberSaveable { mutableStateOf("粘贴平台分享链接，或从其他 APP 分享到 LinkSaver。") }
    var candidates by remember { mutableStateOf<List<MediaCandidate>>(emptyList()) }
    // Native results are retained while the hidden page resolver supplements photo/Live Photo assets.
    var pendingNativeCandidates by remember { mutableStateOf<List<MediaCandidate>>(emptyList()) }
    var resultTitle by rememberSaveable { mutableStateOf("") }
    var resultAuthor by rememberSaveable { mutableStateOf("") }
    var resultCoverUrl by rememberSaveable { mutableStateOf("") }
    var resultDurationMs by rememberSaveable { mutableStateOf(-1L) }
    var activeTab by rememberSaveable { mutableStateOf(0) }
    var tasks by remember { mutableStateOf(downloads.tasks()) }
    var candidateDownloadTaskIds by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var candidateDownloadTasks by remember { mutableStateOf<Map<String, DownloadRepository.Task>>(emptyMap()) }
    var isParsing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val platformResolverLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        isParsing = false
        val data = result.data
        val rawCandidates = data?.getStringExtra(PlatformWebResolverActivity.EXTRA_CANDIDATES_JSON).orEmpty()
        val parsedCandidates = runCatching {
            val array = JSONArray(rawCandidates)
            (0 until array.length()).mapNotNull { index ->
                MediaCandidate.fromJson(array.optJSONObject(index) ?: JSONObject())
            }
        }.getOrDefault(emptyList())
        val diagnostics = runCatching {
            JSONObject(data?.getStringExtra(PlatformWebResolverActivity.EXTRA_DIAGNOSTICS).orEmpty())
        }.getOrNull()
        val workIdLine = diagnostics?.optString("expectedAwemeId")
            ?.takeIf { it.isNotBlank() && it != "null" }
            ?.let { "作品 ID：$it" }
            .orEmpty()

        val nativeCandidates = pendingNativeCandidates
        pendingNativeCandidates = emptyList()
        val combinedCandidates = nativeCandidates + parsedCandidates
        // When the same gallery slot is present in both routes, never keep a known
        // watermarked download_url_list result if a better public image URL exists.
        val preferredImageSlots = combinedCandidates
            .filter { it.kind == MediaKind.IMAGE && it.watermark != WatermarkStatus.PLATFORM_MARKED_WATERMARKED }
            .mapNotNull { Regex("""douyin\.images\[(\d+)]""").find(it.sourceField)?.value }
            .toSet()
        val mergedCandidates = combinedCandidates
            .filterNot { candidate ->
                candidate.kind == MediaKind.IMAGE &&
                    candidate.watermark == WatermarkStatus.PLATFORM_MARKED_WATERMARKED &&
                    Regex("""douyin\.images\[(\d+)]""").find(candidate.sourceField)?.value?.let { it in preferredImageSlots } == true
            }
            .distinctBy { it.kind.name + "|" + it.url }
        if (result.resultCode == Activity.RESULT_OK && mergedCandidates.isNotEmpty()) {
            data?.getStringExtra(PlatformWebResolverActivity.EXTRA_TITLE)
                ?.takeIf { it.isNotBlank() }?.let { resultTitle = it }
            data?.getStringExtra(PlatformWebResolverActivity.EXTRA_AUTHOR)
                ?.takeIf { it.isNotBlank() }?.let { resultAuthor = it }
            data?.getStringExtra(PlatformWebResolverActivity.EXTRA_COVER_URL)
                ?.takeIf { it.startsWith("https://") }?.let { resultCoverUrl = it }
            data?.getLongExtra(PlatformWebResolverActivity.EXTRA_DURATION_MS, -1L)
                ?.takeIf { it > 0L }?.let { resultDurationMs = it }
            candidates = mergedCandidates
            val message = data?.getStringExtra(PlatformWebResolverActivity.EXTRA_MESSAGE).orEmpty()
            val supplementLine = if (nativeCandidates.isNotEmpty()) {
                "已合并原生解析与网页公开数据补充结果：原生 ${nativeCandidates.size} 项，网页 ${parsedCandidates.size} 项。"
            } else ""
            val errors = data?.getStringExtra(PlatformWebResolverActivity.EXTRA_ERRORS).orEmpty()
            status = listOf(message, supplementLine, workIdLine, errors).filter { it.isNotBlank() }.joinToString("\n")
        } else if (nativeCandidates.isNotEmpty()) {
            candidates = nativeCandidates
            val message = data?.getStringExtra(PlatformWebResolverActivity.EXTRA_MESSAGE)
                ?: data?.getStringExtra(PlatformWebResolverActivity.EXTRA_ERROR)
                ?: "网页补充解析没有返回更多资源。"
            val errors = data?.getStringExtra(PlatformWebResolverActivity.EXTRA_ERRORS).orEmpty()
            status = listOf(
                "网页补充解析未成功，已保留原生解析得到的 ${nativeCandidates.size} 项资源。",
                message, workIdLine, errors
            ).filter { it.isNotBlank() }.joinToString("\n")
        } else {
            candidates = emptyList()
            resultTitle = ""
            resultAuthor = ""
            resultCoverUrl = ""
            resultDurationMs = -1L
            val message = data?.getStringExtra(PlatformWebResolverActivity.EXTRA_MESSAGE)
                ?: data?.getStringExtra(PlatformWebResolverActivity.EXTRA_ERROR)
                ?: "抖音页面没有返回可用的公开媒体资源。"
            val errors = data?.getStringExtra(PlatformWebResolverActivity.EXTRA_ERRORS).orEmpty()
            status = listOf(message, workIdLine, errors).filter { it.isNotBlank() }.joinToString("\n")
        }
    }


    LaunchedEffect(sharedText) {
        if (sharedText.isNotBlank()) {
            input = sharedText
            activeTab = 0
            status = "已接收到其他 APP 分享的内容，可以开始解析。"
        }
    }

    val checkForUpdates: (Boolean) -> Unit = { manual ->
        if (!isCheckingUpdate) {
            isCheckingUpdate = true
            updateMessage = "正在检查 GitHub 最新正式版…"
            scope.launch {
                try {
                    val release = updateManager.fetchLatestRelease()
                    latestRelease = release
                    if (release == null) {
                        updateMessage = "当前已是最新版本 " + updateManager.currentVersion() + "。"
                    } else {
                        updateMessage = "发现新版本 " + release.version + "。"
                        if (manual || !updateManager.wasReleaseDismissed(release.version)) {
                            showUpdatePrompt = true
                        }
                    }
                } catch (error: Exception) {
                    updateMessage = "检查更新失败：" + (error.message ?: "网络连接异常") + "。可在「设置」中重试。"
                } finally {
                    isCheckingUpdate = false
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        delay(700)
        checkForUpdates(false)
    }

    LaunchedEffect(updateDownloadId) {
        val id = updateDownloadId ?: return@LaunchedEffect
        while (true) {
            val progress = withContext(Dispatchers.IO) { updateManager.queryDownload(id) }
            when {
                progress == null -> {
                    updateMessage = "找不到更新下载任务，请重新检查更新。"
                    updateManager.clearPendingDownload()
                    updateDownloadId = null
                    break
                }
                progress.isSuccessful -> {
                    val apk = updateManager.downloadedApkFile(id)
                    if (apk != null) {
                        updateMessage = "更新包 " + (updateManager.pendingDownloadVersion() ?: "") + " 已下载完成，可安装。"
                        showInstallPrompt = true
                    } else {
                        updateMessage = "下载完成，但没有找到 APK 文件。请重新下载。"
                    }
                    break
                }
                progress.isFailed -> {
                    updateMessage = "更新包下载失败（原因码 " + progress.reason + "），请检查网络后重试。"
                    updateManager.clearPendingDownload()
                    updateDownloadId = null
                    break
                }
                else -> {
                    updateMessage = "更新包下载中：" + progress.progressPercent + "%（" + progress.statusLabel + "）。"
                    delay(1000)
                }
            }
        }
    }

    val beginUpdateDownload: () -> Unit = {
        val release = latestRelease
        if (release == null) {
            updateMessage = "没有可下载的更新版本，请重新检查。"
        } else {
            runCatching { updateManager.enqueueDownload(release) }
                .onSuccess { id ->
                    updateDownloadId = id
                    updateMessage = "已交给 Android 下载服务下载 " + release.version + "，可在通知栏查看进度。"
                    showUpdatePrompt = false
                }
                .onFailure { error ->
                    updateMessage = "创建更新下载任务失败：" + error.message
                }
        }
    }

    val installDownloadedUpdate: () -> Unit = {
        val apk = updateDownloadId?.let { updateManager.downloadedApkFile(it) }
        if (apk == null) {
            updateMessage = "没有找到已完成的更新包，请重新下载。"
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            updateMessage = "请在系统设置中允许 LinkSaver 安装未知来源应用，返回后再次点击「安装已下载更新」。"
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                        .setData(Uri.parse("package:" + context.packageName))
                )
            }.onFailure { error ->
                updateMessage = "无法打开安装权限设置：" + error.message
            }
        } else {
            runCatching { context.startActivity(updateManager.createInstallIntent(apk)) }
                .onFailure { error -> updateMessage = "无法启动系统安装器：" + error.message }
        }
    }

    LaunchedEffect(activeTab) {
        if (activeTab == 1 || activeTab == 2) {
            while (true) {
                tasks = downloads.tasks()
                delay(1200)
            }
        }
    }

    // Mirror the real background-worker state into result cards while they are visible.

    LaunchedEffect(activeTab, candidateDownloadTaskIds) {
        if (activeTab == 0 && candidateDownloadTaskIds.isNotEmpty()) {
            while (true) {
                val latestTasks = withContext(Dispatchers.IO) { downloads.tasks() }
                tasks = latestTasks
                val tasksById = latestTasks.associateBy { it.id }

                // When a file is deleted from Library, its task record disappears.
                // Remove the stale mapping too, which resets its result card to Download.
                val retainedIds = retainExistingCandidateTaskIds(candidateDownloadTaskIds, latestTasks)
                val latestByCandidate = retainedIds.mapNotNull { (url, taskId) ->
                    tasksById[taskId]?.let { task -> url to task }
                }.toMap()
                candidateDownloadTaskIds = retainedIds
                candidateDownloadTasks = latestByCandidate

                val hasActiveTask = latestByCandidate.values.any { task ->
                    task.status == "等待中" || task.status == "下载中"
                }
                if (!hasActiveTask) break
                delay(500)
            }
        }
    }


    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().hazeSource(state = hazeState)) {
            SoftGlassBackdrop()
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets(0, 0, 0, 0)
            ) { scaffoldPadding ->
                Box(
                    Modifier.fillMaxSize()
                        .padding(scaffoldPadding)
                        .statusBarsPadding()
                ) {
                Box(
                    Modifier.widthIn(max = 760.dp)
                        .fillMaxSize()
                        .align(Alignment.TopCenter)
                ) {
                    AnimatedContent(
                        targetState = activeTab,
                        modifier = Modifier.fillMaxSize(),
                        transitionSpec = {
                            (fadeIn(tween(210)) +
                                slideInHorizontally(tween(240)) { fullWidth -> fullWidth / 18 }) togetherWith
                                (fadeOut(tween(135)) +
                                    slideOutHorizontally(tween(185)) { fullWidth -> -fullWidth / 24 })
                        },
                        label = "LinkSaverTabTransition"
                    ) { targetTab ->
                        when (targetTab) {
                0 -> HomeScreen(
                    rootHazeState = hazeState,
                    listState = homeListState,
                    downloadTasks = candidateDownloadTasks,
                    input = input,
                    onInput = { input = it },
                    status = status,
                    candidates = candidates,
                    isParsing = isParsing,
                    resultTitle = resultTitle,
                    resultAuthor = resultAuthor,
                    resultCoverUrl = resultCoverUrl,
                    resultDurationMs = resultDurationMs,
                    onPaste = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        input = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                        status = if (input.isBlank()) "剪贴板没有文本内容。" else "已粘贴剪贴板内容。"
                    },
                    onParse = {
                        val analysis = LinkAnalyzer.analyze(input)
                        when (analysis.type) {
                            LinkType.DIRECT_MEDIA -> {
                                val kind = analysis.directKind
                                candidates = listOf(
                                    MediaCandidate(
                                        url = analysis.url!!,
                                        kind = kind,
                                        sourceField = "direct-link",
                                        watermark = WatermarkStatus.UNKNOWN
                                    )
                                )
                                resultTitle = "媒体直链"
                                resultAuthor = ""
                                resultCoverUrl = ""
                                resultDurationMs = -1L
                                status = "已识别直链。请选择下载。"
                            }
                            LinkType.PLATFORM_SHARE -> {
                                candidates = emptyList()
                                resultTitle = ""
                                resultAuthor = ""
                                resultCoverUrl = ""
                                resultDurationMs = -1L
                                if (analysis.platform == Platform.BILIBILI) {
                                    isParsing = true
                                    status = "正在通过哔哩哔哩公开接口解析视频或图文动态…"
                                    scope.launch {
                                        try {
                                            val result = BilibiliNativeParser.parse(input)
                                            resultTitle = result.title
                                            resultAuthor = result.author
                                            resultCoverUrl = result.coverUrl
                                            resultDurationMs = result.durationMs
                                            candidates = result.candidates
                                            status = result.message + "\n详情来源：" + result.source
                                        } catch (error: Exception) {
                                            candidates = emptyList()
                                            status = error.message ?: "哔哩哔哩原生解析失败。"
                                        } finally {
                                            isParsing = false
                                        }
                                    }
                                } else if (analysis.platform == Platform.DOUYIN) {
                                    isParsing = true
                                    candidates = emptyList()
                                    resultTitle = ""
                                    resultAuthor = ""
                                    resultCoverUrl = ""
                                    resultDurationMs = -1L
                                    status = "正在通过抖音原生公开详情解析逻辑读取作品…"
                                    pendingNativeCandidates = emptyList()
                                    scope.launch {
                                        try {
                                            // Ordinary videos stay on the fast native path.
                                            // Photo notes and Live Photos additionally run the hidden
                                            // page resolver so missing gallery/live assets can be merged in.
                                            val result = DouyinNativeParser.parse(input)
                                            resultTitle = result.title
                                            resultAuthor = result.author
                                            resultCoverUrl = result.coverUrl
                                            resultDurationMs = result.durationMs
                                            candidates = result.candidates
                                            val nativeSummary = result.message +
                                                "\n作品 ID：" + result.awemeId +
                                                "\n详情来源：" + result.detailEndpoint
                                            if (result.isPhotoWork || result.imageCount > 0 || DouyinNativeParser.isPhotoShareText(input)) {
                                                pendingNativeCandidates = result.candidates
                                                status = nativeSummary + "\n正在补充图集原图与动态图片资源…"
                                                runCatching {
                                                    platformResolverLauncher.launch(
                                                        Intent(context, PlatformWebResolverActivity::class.java)
                                                            .putExtra(PlatformWebResolverActivity.EXTRA_SHARE_TEXT, input)
                                                    )
                                                }.onFailure { fallbackError ->
                                                    pendingNativeCandidates = emptyList()
                                                    isParsing = false
                                                    status = nativeSummary + "\n网页补充启动失败，保留原生结果：" +
                                                        (fallbackError.message ?: "启动失败")
                                                }
                                            } else {
                                                status = nativeSummary
                                                isParsing = false
                                            }
                                        } catch (error: Exception) {
                                            candidates = emptyList()
                                            status = "抖音原生解析未成功（${error.message ?: "公开接口未返回可用资源"}），正在切换到页面公开数据捕获…"
                                            runCatching {
                                                platformResolverLauncher.launch(
                                                    Intent(context, PlatformWebResolverActivity::class.java)
                                                        .putExtra(PlatformWebResolverActivity.EXTRA_SHARE_TEXT, input)
                                                )
                                            }.onFailure { fallbackError ->
                                                isParsing = false
                                                status = "抖音原生解析失败：${error.message ?: "未知错误"}\n页面捕获启动失败：${fallbackError.message ?: "启动失败"}"
                                            }
                                        }
                                    }
                                } else {
                                    status = "正在打开第三方平台解析页面…"
                                    context.startActivity(
                                        Intent(context, HelloTikWebActivity::class.java)
                                            .putExtra(HelloTikWebActivity.EXTRA_SHARE_URL, analysis.url)
                                            .putExtra(HelloTikWebActivity.EXTRA_SHARE_TEXT, input)
                                    )
                                }
                            }
                            else -> {
                                candidates = emptyList()
                                status = analysis.message
                            }
                        }
                    },

                    onDownload = { candidate ->
                        val requestUserAgent = if (
                            candidate.sourceField.startsWith("douyin.", ignoreCase = true)
                        ) DouyinNativeParser.DOWNLOAD_USER_AGENT else null
                        runCatching {
                            downloads.enqueue(
                                candidate = candidate,
                                pageReferer = candidate.referer,
                                userAgentOverride = requestUserAgent
                            )
                        }
                            .onSuccess { taskId ->
                                val folder = when (candidate.kind) {
                                    MediaKind.IMAGE -> "Pictures"
                                    MediaKind.AUDIO -> "Music"
                                    else -> "Movies"
                                }
                                candidateDownloadTaskIds =
                                    candidateDownloadTaskIds + (candidate.url to taskId)
                                tasks = downloads.tasks()
                                val initialTask = tasks.firstOrNull { it.id == taskId }
                                    ?: DownloadRepository.Task(
                                        id = taskId,
                                        title = candidate.fileExtension,
                                        status = "等待中",
                                        progress = 0,
                                        downloadedBytes = 0L,
                                        totalBytes = 0L,
                                        mimeType = candidate.mimeType,
                                        localUri = null
                                    )
                                candidateDownloadTasks =
                                    candidateDownloadTasks + (candidate.url to initialTask)
                                status = "下载任务已加入队列：$folder/LinkSaver。当前卡片会显示实时进度，也可在「下载」页查看全部任务。"
                            }
                            .onFailure { status = "下载任务创建失败：" + (it.message ?: "未知错误") }
                    }
                )
                1 -> DownloadListScreen("下载任务", tasks, downloads, listState = downloadsListState, onRefresh = { tasks = downloads.tasks() })
                2 -> DownloadListScreen("本地媒体", tasks, downloads, listState = libraryListState, onRefresh = { tasks = downloads.tasks() }, libraryMode = true)
                else -> SettingsScreen(
                    currentVersion = updateManager.currentVersion(),
                    updateStatus = updateMessage,
                    isCheckingUpdate = isCheckingUpdate,
                    hasDownloadedUpdate = updateDownloadId?.let { updateManager.downloadedApkFile(it) != null } == true,
                    onCheckUpdate = { checkForUpdates(true) },
                    onInstallUpdate = installDownloadedUpdate,
                    scrollState = settingsScrollState
                )
                        }
                    }
                }
            }
        }
        }
        GlassHeader(
            hazeState = hazeState,
            modifier = Modifier.align(Alignment.TopCenter)
        )
        val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        AnimatedVisibility(
            visible = !imeVisible,
            enter = fadeIn(tween(150)) + slideInVertically(tween(210)) { height -> height / 2 },
            exit = fadeOut(tween(105)) + slideOutVertically(tween(165)) { height -> height / 2 },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            GlassBottomBar(
                hazeState = hazeState,
                selected = activeTab,
                onSelected = { activeTab = it }
            )
        }
    }

    if (showUpdatePrompt && latestRelease != null) {
        val release = latestRelease!!
        AlertDialog(
            onDismissRequest = {
                updateManager.dismissRelease(release.version)
                showUpdatePrompt = false
            },
            title = { Text("发现 LinkSaver 新版本 " + release.version) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(release.name, fontWeight = FontWeight.Bold)
                    Text(
                        release.notes.ifBlank { "此版本包含功能改进与问题修复。" }.take(900),
                        color = Muted,
                        fontSize = 12.sp
                    )
                    Text("下载后将由 Android 系统显示安装确认；不会静默安装。", color = Muted, fontSize = 11.sp)
                }
            },
            confirmButton = {
                Button(onClick = beginUpdateDownload) { Text("下载并更新") }
            },
            dismissButton = {
                TextButton(onClick = {
                    updateManager.dismissRelease(release.version)
                    showUpdatePrompt = false
                }) { Text("稍后") }
            }
        )
    }

    if (showInstallPrompt) {
        AlertDialog(
            onDismissRequest = { showInstallPrompt = false },
            title = { Text("更新包已下载") },
            text = { Text("LinkSaver " + (updateManager.pendingDownloadVersion() ?: "") + " 已下载完成。现在打开 Android 系统安装界面吗？") },
            confirmButton = {
                Button(onClick = {
                    showInstallPrompt = false
                    installDownloadedUpdate()
                }) { Text("安装更新") }
            },
            dismissButton = {
                TextButton(onClick = { showInstallPrompt = false }) { Text("稍后") }
            }
        )
    }

}



@Composable
private fun SoftGlassBackdrop() {
    Canvas(Modifier.fillMaxSize()) {
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color(0xFFF8FAFF),
                    Color(0xFFEAF0FF),
                    Color(0xFFF0ECFF)
                ),
                start = Offset.Zero,
                end = Offset(size.width, size.height)
            )
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFFBFD5FF).copy(alpha = 0.48f), Color.Transparent),
                center = Offset(size.width * 0.08f, size.height * 0.12f),
                radius = size.minDimension * 0.72f
            ),
            radius = size.minDimension * 0.72f,
            center = Offset(size.width * 0.08f, size.height * 0.12f)
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFFD8C8FF).copy(alpha = 0.38f), Color.Transparent),
                center = Offset(size.width * 0.92f, size.height * 0.80f),
                radius = size.minDimension * 0.62f
            ),
            radius = size.minDimension * 0.62f,
            center = Offset(size.width * 0.92f, size.height * 0.80f)
        )
    }
}

@Composable
private fun GlassHeader(
    hazeState: HazeState,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(28.dp)
    val glassStyle = remember {
        GlassStyle.regular.then {
            backgroundColor(Color(0xFFF7F9FF).copy(alpha = 0.80f))
            tint(Color(0xFFEAF1FF).copy(alpha = 0.12f))
            specularIntensity(0.18f)
            ambientResponse(0.14f)
            edgeSoftness(16.dp)
            shape(shape)
            chromaticAberrationStrength(0.025f)
            edgeShadow(Color.Transparent)
            edgeOutline(Color.Transparent, 0.dp)
            rimHighlight(0.07f, 0.6.dp, 0.035f)
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = 14.dp, end = 14.dp, top = 0.dp, bottom = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        val compact = maxWidth < 360.dp
        val headerHeight = if (compact) 68.dp else 76.dp
        Box(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxWidth()
                .height(headerHeight)
                .shadow(12.dp, shape, clip = false)
                .clip(shape)
        ) {
            Box(
                Modifier
                    .matchParentSize()
                    .hazeGlass(
                        input = HazeInput.Sources(hazeState),
                        style = glassStyle
                    )
            )

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = if (compact) 13.dp else 17.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .shadow(6.dp, RoundedCornerShape(16.dp), clip = false)
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    Color(0xFF27C7F4),
                                    Color(0xFF3978F6),
                                    Color(0xFF806BEF)
                                )
                            )
                        )
                        .border(
                            1.dp,
                            Brush.verticalGradient(
                                listOf(Color.White.copy(alpha = 0.92f), Color.White.copy(alpha = 0.28f))
                            ),
                            RoundedCornerShape(16.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_linksaver_mark),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize().padding(2.dp),
                        contentScale = ContentScale.Fit
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        "LinkSaver",
                        color = Color(0xFF1B2948),
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = if (compact) 18.sp else 20.sp
                    )
                    Text(
                        "一键解析 · 轻松下载",
                        color = Color(0xFF5B6F91),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                Spacer(Modifier.weight(1f))
                if (!compact) {
                    Text(
                        "LINK MEDIA",
                        color = Color(0xFF5E76A7),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.1.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun GlassBottomBar(
    hazeState: HazeState,
    selected: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val labels = listOf("首页", "下载", "媒体库", "设置")
    val barInteraction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(30.dp)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .displayCutoutPadding()
            .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        val width = maxWidth.coerceAtMost(560.dp)
        val itemWidth = (width - 8.dp) / labels.size
        val indicatorOffset by animateDpAsState(
            targetValue = itemWidth * selected,
            animationSpec = spring(dampingRatio = 0.72f, stiffness = 280f),
            label = "glass-tab-indicator"
        )
        val glowOffset by animateDpAsState(
            targetValue = itemWidth * selected,
            animationSpec = spring(dampingRatio = 0.90f, stiffness = 165f),
            label = "glass-tab-glow"
        )
        val indicatorScale = remember { Animatable(1f) }
        LaunchedEffect(selected) {
            indicatorScale.snapTo(0.92f)
            indicatorScale.animateTo(
                1f,
                animationSpec = spring(dampingRatio = 0.58f, stiffness = 440f)
            )
        }

        val glassStyle = remember {
            GlassStyle.clear.then {
                backgroundColor(Color(0xFFF8FAFF).copy(alpha = 0.93f))
                tint(Color(0xFFEAF2FF).copy(alpha = 0.08f))
                specularIntensity(0.18f)
                ambientResponse(0.12f)
                edgeSoftness(16.dp)
                shape(shape)
                chromaticAberrationStrength(0.025f)
                edgeShadow(Color.Transparent)
                edgeOutline(Color.Transparent, 0.dp)
                rimHighlight(0.08f, 0.6.dp, 0.04f)
                pressed {
                    lightingIntensity(1f)
                    refractionMultiplier(1.08f)
                    whitePointDelta(0.04f)
                    scale(0.99f)
                }
                interactionLightRadiusFraction(0.82f)
                interactionPositionAnimationSpec(
                    spring(dampingRatio = 0.78f, stiffness = 280f)
                )
            }
        }

        Box(
            modifier = Modifier
                .width(width)
                .height(82.dp)
                .shadow(12.dp, shape, clip = false)
                .clip(shape)
                .hazeGlass(
                    input = HazeInput.Sources(hazeState),
                    style = glassStyle,
                    interactionSource = barInteraction
                )
        ) {
            Box(
                modifier = Modifier
                    .offset(x = glowOffset + 4.dp, y = 22.dp)
                    .width(itemWidth)
                    .height(40.dp)
                    .clip(RoundedCornerShape(30.dp))
                    .background(
                        Brush.radialGradient(
                            listOf(
                                Color(0xFF76C7FF).copy(alpha = 0.52f),
                                Color(0xFF9C8CFF).copy(alpha = 0.30f),
                                Color.Transparent
                            )
                        )
                    )
                    .blur(17.dp)
            )

            Box(
                modifier = Modifier
                    .offset(x = indicatorOffset + 4.dp, y = 7.dp)
                    .width(itemWidth)
                    .height(68.dp)
                    .graphicsLayer {
                        scaleX = indicatorScale.value
                        scaleY = indicatorScale.value
                    }
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = 0.68f),
                                Color(0xFFDDEAFF).copy(alpha = 0.48f),
                                Color(0xFFC9D9FF).copy(alpha = 0.34f)
                            )
                        )
                    )
                    .border(
                        0.6.dp,
                        Color.White.copy(alpha = 0.52f),
                        RoundedCornerShape(24.dp)
                    )
            )

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 4.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                labels.forEachIndexed { index, label ->
                    val isSelected = selected == index
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(22.dp))
                            .clickable(
                                interactionSource = barInteraction,
                                indication = null
                            ) {
                                if (selected != index) onSelected(index)
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        AnimatedContent(
                            targetState = isSelected,
                            transitionSpec = {
                                (fadeIn(tween(170)) +
                                    slideInVertically(tween(210)) { height -> height / 3 }) togetherWith
                                    (fadeOut(tween(110)) +
                                        slideOutVertically(tween(160)) { height -> -height / 3 })
                            },
                            label = "tab-content-$index"
                        ) { active ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                IconSprite(
                                    index = 17 + index,
                                    modifier = Modifier.size(if (active) 21.dp else 20.dp),
                                    tint = if (active) Color(0xFF2D62C7) else Color(0xFF53627D)
                                )
                                Text(
                                    label,
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 1.dp),
                                    color = if (active) Color(0xFF2857B3) else Color(0xFF4E5D77),
                                    fontSize = if (active) 10.5.sp else 10.sp,
                                    lineHeight = 12.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GlassActionButton(
    hazeState: HazeState,
    text: String,
    symbol: String,
    primary: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    height: Dp = 56.dp,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(19.dp)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.965f else 1f,
        animationSpec = spring(dampingRatio = 0.56f, stiffness = 600f),
        label = "glass-button-press"
    )
    val glassStyle = remember(primary) {
        GlassStyle.regular.then {
            // One glass layer only: let Haze render the refraction and specular response.
            // The tint is deliberately chromatic rather than grey/white.
            backgroundColor(
                if (primary) Color(0xFF245DB8).copy(alpha = 0.30f)
                else Color(0xFF9FC5F5).copy(alpha = 0.13f)
            )
            tint(
                if (primary) Color(0xFF79AEFF).copy(alpha = 0.24f)
                else Color(0xFFBBD9FF).copy(alpha = 0.20f)
            )
            specularIntensity(0.92f)
            ambientResponse(0.52f)
            edgeSoftness(2.0.dp)
            shape(shape)
            chromaticAberrationStrength(0.10f)
            edgeShadow(Color(0xFF173F82).copy(alpha = 0.15f))
            edgeOutline(Color.White.copy(alpha = 0.64f), 0.8.dp)
            rimHighlight(0.88f, 1.15.dp, 0.19f)
            pressed {
                lightingIntensity(1.0f)
                refractionMultiplier(1.12f)
                whitePointDelta(0.045f)
                scale(0.98f)
            }
            interactionLightRadiusFraction(0.90f)
            interactionPositionAnimationSpec(
                spring(dampingRatio = 0.82f, stiffness = 330f)
            )
        }
    }

    Box(
        modifier = modifier
            .height(height)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .shadow(if (primary) 10.dp else 6.dp, shape, clip = false)
            .clip(shape)
            .hazeGlass(
                input = HazeInput.Sources(hazeState),
                style = glassStyle,
                interactionSource = interaction
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick
            )
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                symbol,
                color = if (primary) Color.White else Color(0xFF315A9E),
                fontSize = 21.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text,
                color = if (primary) Color.White else Color(0xFF24365B),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun DownloadGlassActionButton(
    text: String,
    symbol: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    height: Dp = 46.dp,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.985f else 1f,
        animationSpec = spring(dampingRatio = 0.70f, stiffness = 620f),
        label = "download-action-press"
    )
    val sheen by animateFloatAsState(
        targetValue = if (pressed) 0.78f else 1f,
        animationSpec = tween(durationMillis = 180),
        label = "download-action-sheen"
    )

    Box(
        modifier = modifier
            .height(height)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
                alpha = if (enabled) 1f else 0.76f
            }
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFFB7D7FF).copy(alpha = 0.18f * sheen),
                        Color(0xFF214F9B).copy(alpha = 0.10f),
                        Color(0xFF8EB9F7).copy(alpha = 0.15f * sheen)
                    )
                )
            )
            .border(
                width = 0.6.dp,
                brush = Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.26f),
                        Color(0xFFB9D6FF).copy(alpha = 0.13f)
                    )
                ),
                shape = shape
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick
            )
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.07f * sheen),
                            Color.Transparent,
                            Color(0xFF153E83).copy(alpha = 0.045f)
                        )
                    )
                )
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                symbol,
                color = Color.White,
                fontSize = 19.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun HomeScreen(
    rootHazeState: HazeState,
    listState: LazyListState,
    downloadTasks: Map<String, DownloadRepository.Task>,
    input: String,
    onInput: (String) -> Unit,
    status: String,
    candidates: List<MediaCandidate>,
    isParsing: Boolean,
    resultTitle: String,
    resultAuthor: String,
    resultCoverUrl: String,
    resultDurationMs: Long,
    onPaste: () -> Unit,
    onParse: () -> Unit,
    onDownload: (MediaCandidate) -> Unit
) {
    val actionHazeState = rememberHazeState()
    val resultScrollScope = rememberCoroutineScope()

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().imePadding(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = 16.dp,
            top = 98.dp,
            end = 16.dp,
            bottom = 160.dp
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            val bannerShape = RoundedCornerShape(24.dp)
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                shape = bannerShape
            ) {
                Box(Modifier.fillMaxWidth()) {
                    Box(
                        Modifier
                            .matchParentSize()
                            .hazeSource(state = actionHazeState)
                    ) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.linearGradient(
                                        listOf(
                                            Color(0xFF5E66CF).copy(alpha = 0.96f),
                                            Color(0xFF397FDC).copy(alpha = 0.92f),
                                            Color(0xFF527FE7).copy(alpha = 0.90f)
                                        )
                                    ),
                                    bannerShape
                                )
                        )
                    }
                    Column(
                        Modifier.fillMaxWidth().padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                    Text("SMART LINK MEDIA", color = Color(0xFFDCE8FF), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Text("一键解析，轻松保存", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 23.sp)
                    Text("粘贴分享文案，或从其他应用分享链接；抖音和哔哩哔哩结果直接在本页展示。", color = Color(0xFFF0F4FF), fontSize = 12.sp)
                    OutlinedTextField(
                        value = input,
                        onValueChange = onInput,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFFF9FBFF)),
                        label = {
                            Text("分享链接 / 分享文案", fontSize = 12.sp)
                        },
                        minLines = 3,
                        maxLines = 5,
                        placeholder = {
                            Text(
                                "粘贴抖音、小红书、B站等平台分享文案或媒体直链…",
                                color = Color(0xFF64748B),
                                fontSize = 13.sp
                            )
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = Color(0xFFF9FBFF),
                            unfocusedContainerColor = Color(0xFFF9FBFF),
                            disabledContainerColor = Color(0xFFF1F5FB),
                            focusedTextColor = Color(0xFF17233D),
                            unfocusedTextColor = Color(0xFF17233D),
                            focusedPlaceholderColor = Color(0xFF64748B),
                            unfocusedPlaceholderColor = Color(0xFF64748B),
                            focusedLabelColor = Color(0xFF315FC6),
                            unfocusedLabelColor = Color(0xFF53627A),
                            focusedBorderColor = Color(0xFF315FC6),
                            unfocusedBorderColor = Color(0xFFB8C5D9),
                            cursorColor = Color(0xFF315FC6)
                        )
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        GlassActionButton(
                            hazeState = actionHazeState,
                            text = "粘贴链接",
                            symbol = "↧",
                            primary = false,
                            enabled = true,
                            modifier = Modifier.weight(1f),
                            onClick = onPaste
                        )
                        GlassActionButton(
                            hazeState = actionHazeState,
                            text = if (isParsing) "解析中…" else "识别并解析",
                            symbol = "⌕",
                            primary = true,
                            enabled = !isParsing,
                            modifier = Modifier.weight(1.2f),
                            onClick = onParse
                        )
                    }
                }
            }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("当前状态", fontWeight = FontWeight.Bold, color = Ink)
                    Text(status, color = Muted, fontSize = 12.sp)
                    if (candidates.isNotEmpty() && !isParsing) {
                        ParseResultNotice(
                            resourceCount = candidates.size,
                            onClick = {
                                resultScrollScope.launch {
                                    listState.animateScrollToItem(3)
                                }
                            }
                        )
                    }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("首批平台", color = Ink, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    listOf(
                        0 to "抖音",
                        1 to "小红书",
                        2 to "哔哩哔哩",
                        3 to "快手",
                        4 to "微博"
                    ).forEach { (iconIndex, name) ->
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            IconSprite(iconIndex, modifier = Modifier.size(42.dp))
                            Text(
                                name,
                                color = Ink,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        }
                    }
                }
                Text("抖音和哔哩哔哩使用原生公开接口解析；小红书、微博和快手目前仍使用实验性解析入口。公开资源会受登录状态、版权、地区及平台风控影响。", color = Muted, fontSize = 10.sp)
            }
        }
        if (candidates.isNotEmpty()) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("解析结果", color = Ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        if (resultCoverUrl.startsWith("https://")) {
                            AsyncImage(
                                model = resultCoverUrl,
                                contentDescription = "作品封面",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(12.dp))
                            )
                        }
                        if (resultTitle.isNotBlank()) Text(resultTitle, color = Ink, fontWeight = FontWeight.SemiBold)
                        if (resultAuthor.isNotBlank()) Text("作者：$resultAuthor", color = Muted, fontSize = 12.sp)
                        if (resultDurationMs > 0) Text("时长：${formatDuration(resultDurationMs)}", color = Muted, fontSize = 12.sp)
                        Text("已找到 ${candidates.count { it.kind == MediaKind.VIDEO }} 个视频版本、${candidates.count { it.kind == MediaKind.AUDIO }} 个音频资源、${candidates.count { it.kind == MediaKind.IMAGE }} 张图片。", color = Muted, fontSize = 11.sp)
                    }
                }
            }

            val videoItems = com.linksaver.app.domain.CandidateRanking.rank(candidates.filter { it.kind == MediaKind.VIDEO })
            val audioItems = com.linksaver.app.domain.CandidateRanking.rank(candidates.filter { it.kind == MediaKind.AUDIO })
            val imageItems = com.linksaver.app.domain.CandidateRanking.rank(candidates.filter { it.kind == MediaKind.IMAGE })
            val highestVideo = videoItems.firstOrNull()
            val smallestVideo = videoItems.lastOrNull()

            if (videoItems.isNotEmpty()) {
                item { Text("视频清晰度", color = Ink, fontWeight = FontWeight.Bold) }
                items(videoItems, key = { it.url }) { candidate ->
                    val label = when {
                        candidate.watermark == WatermarkStatus.PLATFORM_MARKED_WATERMARKED -> "平台标记带水印"
                        candidate == highestVideo && videoItems.size > 1 -> "最高画质"
                        candidate == smallestVideo && videoItems.size > 1 -> "省流 / 小体积"
                        else -> "可选画质"
                    }
                    CandidateCard(
                        candidate = candidate,
                        qualityLabel = label,
                        downloadTask = downloadTasks[candidate.url],
                        onDownload = { onDownload(candidate) }
                    )
                }
                if (videoItems.size > 1) {
                    item {
                        Text(
                            "省流下载会选择平台公开返回的较低分辨率/码率版本，不会重新编码压缩原视频；实际档位以作品可用资源为准。",
                            color = Muted,
                            fontSize = 10.sp
                        )
                    }
                }
            }

            if (audioItems.isNotEmpty()) {
                item { Text("音频", color = Ink, fontWeight = FontWeight.Bold) }
                items(audioItems, key = { "audio_${it.url}" }) { candidate ->
                    CandidateCard(
                        candidate = candidate,
                        qualityLabel = "作品公开音轨",
                        downloadTask = downloadTasks[candidate.url],
                        onDownload = { onDownload(candidate) }
                    )
                }
            }

            if (imageItems.isNotEmpty()) {
                item { Text("图片 / 封面", color = Ink, fontWeight = FontWeight.Bold) }
                items(imageItems, key = { "image_${it.url}" }) { candidate ->
                    CandidateCard(
                        candidate = candidate,
                        qualityLabel = "图片资源",
                        downloadTask = downloadTasks[candidate.url],
                        onDownload = { onDownload(candidate) }
                    )
                }
            }
        }
        item {
            Text(
                "请仅下载你有权保存或使用的内容。水印状态只有在平台数据明确提供标记时才会显示为已确认；未知不代表无水印。",
                color = Muted,
                fontSize = 10.sp
            )
        }
    }
}

@Composable
private fun CandidateCard(
    candidate: MediaCandidate,
    qualityLabel: String,
    downloadTask: DownloadRepository.Task?,
    onDownload: () -> Unit
) {
    val markedWatermark = candidate.watermark == WatermarkStatus.PLATFORM_MARKED_WATERMARKED
    val typeLabel = when (candidate.kind) {
        MediaKind.VIDEO -> "视频"
        MediaKind.AUDIO -> "音频"
        MediaKind.IMAGE -> "图片"
        MediaKind.UNKNOWN -> "媒体"
    }
    val actionLabel = when (candidate.kind) {
        MediaKind.VIDEO -> if (qualityLabel.contains("省流")) "省流下载" else "下载视频"
        MediaKind.AUDIO -> "下载音频"
        MediaKind.IMAGE -> "下载图片"
        MediaKind.UNKNOWN -> "下载"
    }
    val queued = downloadTask?.status == "等待中"
    val running = downloadTask?.status == "下载中"
    val completed = downloadTask?.status == "已完成"
    val failed = downloadTask?.status?.startsWith("失败") == true
    val buttonText = when {
        queued -> "等待开始…"
        running -> "正在下载 · ${downloadTask?.progress ?: 0}%"
        completed -> "下载完成"
        failed -> "重新下载"
        else -> actionLabel
    }
    val buttonSymbol = when {
        completed -> "✓"
        failed -> "↻"
        else -> "↓"
    }
    val cardShape = RoundedCornerShape(20.dp)

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        shape = cardShape
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(cardShape)
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            Color(0xFF345FB7),
                            Color(0xFF397ED1),
                            Color(0xFF536FCB)
                        )
                    )
                )
                .border(
                    1.dp,
                    Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.52f), Color.White.copy(alpha = 0.10f))
                    ),
                    cardShape
                )
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    "$typeLabel · $qualityLabel",
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    if (candidate.kind == MediaKind.VIDEO) candidate.resolutionLabel else candidate.fileExtension.uppercase(),
                    color = Color(0xFFE1EDFF),
                    fontWeight = FontWeight.Bold
                )
            }
            Text(candidate.detailLabel, color = Color(0xFFD8E6FF), fontSize = 11.sp)
            if (candidate.hasAudio == false && candidate.kind == MediaKind.VIDEO) {
                Text("此视频资源未标记包含音轨", color = Color(0xFFD8E6FF), fontSize = 10.sp)
            }
            if (markedWatermark) {
                Text(
                    "平台数据标记此资源可能带水印；仍可下载。此标记只作提示，不影响下载入口。",
                    color = Color(0xFFFFD7B8),
                    fontSize = 11.sp
                )
            }

            if (queued || running) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            if (queued) "已加入下载队列，正在等待任务启动" else "下载进行中",
                            color = Color(0xFFE2EDFF),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.sp
                        )
                        if (running && (downloadTask?.totalBytes ?: 0L) > 0L) {
                            Text(
                                "${downloadTask?.progress ?: 0}%",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                        }
                    }
                    if (running && (downloadTask?.totalBytes ?: 0L) > 0L) {
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { ((downloadTask?.progress ?: 0) / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                            color = Color.White,
                            trackColor = Color.White.copy(alpha = 0.22f)
                        )
                        Text(
                            "${formatBytes(downloadTask?.downloadedBytes ?: 0L)} / ${formatBytes(downloadTask?.totalBytes ?: 0L)}",
                            color = Color(0xFFD8E6FF),
                            fontSize = 10.sp
                        )
                    } else {
                        androidx.compose.material3.LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = Color.White,
                            trackColor = Color.White.copy(alpha = 0.22f)
                        )
                    }
                }
            } else if (completed) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IconSprite(15, modifier = Modifier.size(17.dp))
                    Text(
                        "已保存到设备，可在「媒体库」查看",
                        color = Color(0xFFD9FFEF),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            } else if (failed) {
                Text(downloadTask?.status.orEmpty(), color = Color(0xFFFFD1D1), fontSize = 11.sp)
            }

            DownloadGlassActionButton(
                text = buttonText,
                symbol = buttonSymbol,
                enabled = !queued && !running && !completed,
                modifier = Modifier.fillMaxWidth(),
                height = 46.dp,
                onClick = onDownload
            )
        }
    }
}

@Composable
private fun ParseResultNotice(
    resourceCount: Int,
    onClick: () -> Unit
) {
    val transition = rememberInfiniteTransition(label = "parse-result-notice")
    val arrowOffset by transition.animateFloat(
        initialValue = 0f,
        targetValue = -5f,
        animationSpec = infiniteRepeatable(
            animation = tween(560, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "parse-result-arrow"
    )
    val glowAlpha by transition.animateFloat(
        initialValue = 0.12f,
        targetValue = 0.30f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "parse-result-glow"
    )
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.linearGradient(listOf(Color(0xFF244DB8), Color(0xFF347FE7), Color(0xFF5A70E9))))
            .clickable(onClick = onClick)
            .padding(14.dp)
    ) {
        Box(
            Modifier
                .matchParentSize()
                .background(Color.White.copy(alpha = glowAlpha), RoundedCornerShape(18.dp))
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                modifier = Modifier.size(42.dp).clip(RoundedCornerShape(15.dp)).background(Color.White.copy(alpha = 0.19f)),
                contentAlignment = Alignment.Center
            ) {
                Text("✓", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 24.sp)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("解析成功 · 找到 $resourceCount 项资源", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                Text("上滑页面查看视频、音频和图片", color = Color.White.copy(alpha = 0.94f), fontWeight = FontWeight.Medium, fontSize = 12.sp)
                Text("也可以点击此处直接跳转到解析结果", color = Color.White.copy(alpha = 0.82f), fontSize = 10.sp)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("↑", modifier = Modifier.offset(y = arrowOffset.dp), color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
                Text("查看", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun DownloadListScreen(
    title: String,
    tasks: List<DownloadRepository.Task>,
    repository: DownloadRepository,
    listState: LazyListState,
    onRefresh: () -> Unit,
    libraryMode: Boolean = false
) {
    val visibleTasks = if (libraryMode) tasks.filter { it.status == "已完成" } else tasks
    val selectableTasks = visibleTasks.filter { it.status == "已完成" || it.status.startsWith("失败") }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var deleteTarget by remember { mutableStateOf<DownloadRepository.Task?>(null) }
    var showBatchDeleteDialog by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(visibleTasks.map { it.id }) {
        selectedIds = selectedIds.intersect(selectableTasks.map { it.id }.toSet())
        if (selectedIds.isEmpty() && selectionMode) selectionMode = false
    }

    fun toggleSelection(task: DownloadRepository.Task) {
        if (task.status != "已完成" && !task.status.startsWith("失败")) return
        selectedIds = if (task.id in selectedIds) selectedIds - task.id else selectedIds + task.id
        selectionMode = true
    }
    fun finishSelection() {
        selectedIds = emptySet()
        selectionMode = false
    }

    Column(
        Modifier.fillMaxSize().padding(start = 16.dp, top = 98.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                Text(title, color = Ink, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                Text(if (libraryMode) "已保存文件记录" else "后台下载任务与进度", color = Muted, fontSize = 11.sp)
            }
            if (selectionMode) {
                TextButton(onClick = {
                    selectedIds = if (selectedIds.size == selectableTasks.size) emptySet()
                    else selectableTasks.map { it.id }.toSet()
                }, enabled = selectableTasks.isNotEmpty()) {
                    Text(if (selectedIds.size == selectableTasks.size) "取消全选" else "全选")
                }
                TextButton(onClick = { finishSelection() }) { Text("取消") }
            } else {
                TextButton(onClick = onRefresh) { Text("刷新") }
                TextButton(onClick = { selectionMode = true }, enabled = selectableTasks.isNotEmpty()) { Text("多选") }
            }
        }

        if (selectionMode) {
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(Color.White.copy(alpha = 0.78f))
                    .border(1.dp, Color.White, RoundedCornerShape(16.dp))
                    .padding(horizontal = 13.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f)) {
                    Text("已选择 " + selectedIds.size + " 项", color = Ink, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text(if (libraryMode) "删除所选媒体文件及其记录" else "完成项删除文件，失败项仅删除记录", color = Muted, fontSize = 10.sp)
                }
                GlassFileActionButton(
                    label = "删除 (" + selectedIds.size + ")",
                    destructive = true,
                    onClick = { if (selectedIds.isNotEmpty()) showBatchDeleteDialog = true }
                )
            }
        }

        if (visibleTasks.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(if (libraryMode) "还没有已完成的本地媒体" else "还没有下载记录", color = Muted)
            }
        } else {
            LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(9.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 132.dp)) {
                items(visibleTasks, key = { it.id }) { task ->
                    val selectable = task.status == "已完成" || task.status.startsWith("失败")
                    val selected = task.id in selectedIds
                    Card(
                        modifier = Modifier.fillMaxWidth()
                            .then(if (selectionMode && selectable) Modifier.clickable { toggleSelection(task) } else Modifier)
                            .border(
                                width = if (selectionMode && selected) 1.5.dp else 0.7.dp,
                                color = when {
                                    selectionMode && selected -> Color(0xFF4778E8)
                                    selectionMode && !selectable -> Color(0xFFE4E8F0)
                                    else -> Color(0xFFE9EDF5)
                                },
                                shape = RoundedCornerShape(20.dp)
                            ),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = when {
                                selectionMode && selected -> Color(0xFFE8F0FF)
                                else -> Color.White
                            }
                        )
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 15.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (selectionMode) {
                                Box(
                                    modifier = Modifier.width(30.dp).height(30.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        modifier = Modifier.size(25.dp).clip(androidx.compose.foundation.shape.CircleShape)
                                            .background(
                                                when {
                                                    !selectable -> Color(0xFFE8EBF1)
                                                    selected -> Color(0xFF356FE5)
                                                    else -> Color.White
                                                }
                                            )
                                            .border(
                                                width = if (selected) 0.dp else 1.5.dp,
                                                color = if (!selectable) Color(0xFFD5DAE4) else Color(0xFF9AA8BE),
                                                shape = androidx.compose.foundation.shape.CircleShape
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (selected) {
                                            Text("✓", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
                                        } else if (!selectable) {
                                            Box(Modifier.size(5.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color(0xFFB8C0CD)))
                                        }
                                    }
                                }
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                Text(task.title, color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                                    modifier = Modifier.fillMaxWidth(), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                    Text(
                                        when {
                                            task.status.startsWith("失败") -> "下载失败"
                                            task.status == "已完成" -> "已完成"
                                            task.status == "下载中" -> "下载中"
                                            task.status == "等待中" -> "等待中"
                                            else -> task.status.substringBefore("：").substringBefore(":").ifBlank { task.status }
                                        },
                                        color = when {
                                            task.status.startsWith("失败") -> Color(0xFFB33A3A)
                                            task.status == "已完成" -> Forest
                                            else -> Color(0xFF315B9D)
                                        }, fontSize = 10.sp, fontWeight = FontWeight.Bold
                                    )
                                    if (selectionMode && !selectable) Text("不可批量删除", color = Muted, fontSize = 10.sp)
                                }
                                if (task.status.startsWith("失败")) {
                                    val failureReason = task.status.removePrefix("失败：").removePrefix("失败:")
                                        .removePrefix("失败").trimStart(' ', '：', ':', '（', '(').trimEnd('）', ')')
                                    if (failureReason.isNotBlank()) {
                                        Text(failureReason, color = Color(0xFF9D4545), fontSize = 11.sp, lineHeight = 16.sp,
                                            modifier = Modifier.fillMaxWidth(), maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    }
                                    if (!selectionMode) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                            GlassFileActionButton(label = "删除失败任务", destructive = true,
                                                onClick = { deleteError = null; deleteTarget = task })
                                        }
                                    }
                                }
                                if (task.totalBytes > 0) {
                                    androidx.compose.material3.LinearProgressIndicator(
                                        progress = { task.progress / 100f }, modifier = Modifier.fillMaxWidth())
                                    Text(task.progress.toString() + "% · " + formatBytes(task.downloadedBytes) + " / " + formatBytes(task.totalBytes),
                                        color = Muted, fontSize = 10.sp)
                                }
                                if (task.status == "已完成" && task.localUri != null && !selectionMode) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.End),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        GlassFileActionButton(label = "打开文件", onClick = { repository.openTask(task) })
                                        GlassFileActionButton(label = "删除文件", destructive = true,
                                            onClick = { deleteError = null; deleteTarget = task })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showBatchDeleteDialog) {
        val selectedTasks = visibleTasks.filter { it.id in selectedIds }
        val completedCount = selectedTasks.count { it.status == "已完成" }
        val failedCount = selectedTasks.count { it.status.startsWith("失败") }
        AlertDialog(
            onDismissRequest = { showBatchDeleteDialog = false },
            title = { Text("批量删除 " + selectedTasks.size + " 项？", color = Ink, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("将删除 " + completedCount + " 个本地媒体文件及其记录。", color = Muted)
                    if (failedCount > 0) Text("另将移除 " + failedCount + " 条失败任务记录，不会删除其他设备文件。", color = Muted)
                    Text("此操作无法撤销。", color = Color(0xFFB33A3A), fontSize = 12.sp)
                }
            },
            confirmButton = {
                GlassFileActionButton(label = "确认删除", destructive = true, onClick = {
                    var successCount = 0
                    var failedCountActual = 0
                    selectedTasks.forEach { task ->
                        val deleted = if (task.status.startsWith("失败")) repository.deleteFailedTask(task)
                        else repository.deleteTask(task)
                        if (deleted) successCount++ else failedCountActual++
                    }
                    showBatchDeleteDialog = false
                    finishSelection()
                    onRefresh()
                    deleteError = if (failedCountActual > 0)
                        "已删除 " + successCount + " 项，另有 " + failedCountActual + " 项删除失败。请刷新后检查。"
                    else null
                })
            },
            dismissButton = { GlassFileActionButton(label = "取消", onClick = { showBatchDeleteDialog = false }) },
            containerColor = Color(0xFFF7F9FF), shape = RoundedCornerShape(24.dp)
        )
    }

    deleteTarget?.let { task ->
        val failedTask = task.status.startsWith("失败")
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(if (failedTask) "删除失败任务？" else "删除本地文件？", color = Ink, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(if (failedTask) "将从下载记录中移除此失败任务，不会删除设备上的其他文件。"
                        else "将从设备存储中永久删除：", color = Muted)
                    Text(task.title, color = Ink, fontWeight = FontWeight.SemiBold)
                    Text(if (failedTask) "删除后该失败记录不会再显示。" else "删除后无法通过 LinkSaver 恢复。", color = Muted, fontSize = 12.sp)
                    deleteError?.let { Text(it, color = Color(0xFFB33A3A), fontSize = 12.sp) }
                }
            },
            confirmButton = {
                GlassFileActionButton(label = "确认删除", destructive = true, onClick = {
                    val deleted = if (failedTask) repository.deleteFailedTask(task) else repository.deleteTask(task)
                    if (deleted) {
                        deleteTarget = null
                        deleteError = null
                        onRefresh()
                    } else {
                        deleteError = "删除失败，文件可能已被移动、删除或系统拒绝访问。"
                        onRefresh()
                    }
                })
            },
            dismissButton = { GlassFileActionButton(label = "取消", onClick = { deleteTarget = null }) },
            containerColor = Color(0xFFF7F9FF), shape = RoundedCornerShape(24.dp)
        )
    }

    deleteError?.let { message ->
        AlertDialog(
            onDismissRequest = { deleteError = null },
            title = { Text("删除结果", color = Ink, fontWeight = FontWeight.Bold) },
            text = { Text(message, color = Muted) },
            confirmButton = { GlassFileActionButton(label = "知道了", onClick = { deleteError = null }) },
            containerColor = Color(0xFFF7F9FF), shape = RoundedCornerShape(24.dp)
        )
    }
}

@Composable
private fun GlassFileActionButton(
    label: String,
    onClick: () -> Unit,
    destructive: Boolean = false
) {
    val shape = RoundedCornerShape(18.dp)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Surface(
        modifier = Modifier
            .height(42.dp)
            .clip(shape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        shape = shape,
        color = if (destructive) Color(0xFFFFF0F0).copy(alpha = if (pressed) 0.96f else 0.84f)
            else Color(0xFFEAF2FF).copy(alpha = if (pressed) 0.98f else 0.88f),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (destructive) Color(0xFFE6A5A5).copy(alpha = 0.52f)
            else Color.White.copy(alpha = 0.92f)
        ),
        shadowElevation = if (pressed) 1.dp else 3.dp
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 15.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val iconIndex = when {
                    destructive || label.contains("删除") -> 8
                    label.contains("打开") -> 6
                    else -> -1
                }
                if (iconIndex >= 0) IconSprite(iconIndex, modifier = Modifier.size(24.dp))
                Text(
                    label,
                    color = if (destructive) Color(0xFFB33A3A) else Color(0xFF315B9D),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
private fun SettingsScreen(
    currentVersion: String,
    updateStatus: String,
    isCheckingUpdate: Boolean,
    hasDownloadedUpdate: Boolean,
    onCheckUpdate: () -> Unit,
    onInstallUpdate: () -> Unit,
    scrollState: androidx.compose.foundation.ScrollState
) {
    Column(
        Modifier.fillMaxSize()
            .verticalScroll(scrollState)
            .padding(start = 18.dp, top = 98.dp, end = 18.dp, bottom = 132.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("设置与说明", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("LinkSaver Android $currentVersion", fontWeight = FontWeight.Bold, color = Ink)
                Text("抖音解析采用 Android 原生 HTTPS 请求：桌面/移动 UA 双路展开短链，依次尝试网页详情、旧 iteminfo、App 详情及分享页 SSR 数据，兼容 aweme_detail 与 item_list 返回结构。结果直接显示在 LinkSaver，不启动 WebView、不打开访客页。", color = Muted, fontSize = 12.sp)
                Divider()
                Text("隐私", fontWeight = FontWeight.Bold, color = Ink)
                Text("抖音解析只请求公开详情数据，不导入抖音登录 Cookie，不伪造签名或绕过验证码。若接口受限，会在本页给出失败阶段和 HTTP/响应形态，不会回退到访客网页。", color = Muted, fontSize = 12.sp)
                Divider()
                Text("平台支持", fontWeight = FontWeight.Bold, color = Ink)
                Text("当前实验重点是抖音单条公开视频：短链展开、公开详情请求、bit_rate 多画质提取和媒体响应检查。小红书、B站、微博和快手暂未完成同等级原生解析。", color = Muted, fontSize = 12.sp)
                Divider()
                Text("更新方式", fontWeight = FontWeight.Bold, color = Ink)
                Text("当前版本：" + currentVersion, color = Muted, fontSize = 12.sp)
                Text(updateStatus, color = Muted, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onCheckUpdate, enabled = !isCheckingUpdate) {
                        Text(if (isCheckingUpdate) "检查中…" else "检查更新")
                    }
                    if (hasDownloadedUpdate) {
                        Button(onClick = onInstallUpdate) { Text("安装已下载更新") }
                    }
                }
                Text("更新包由 Android 下载服务下载；安装前会检查本应用的安装授权，并最终由系统安装器向你确认。", color = Muted, fontSize = 11.sp)
                Divider()
                Text("水印与使用权", fontWeight = FontWeight.Bold, color = Ink)
                Text("只选择平台正常公开提供且允许下载的资源。水印状态未知时如实显示；不擦除、裁切或覆盖其他创作者的署名。需要无水印原片时，请使用创作者提供或授权的原始文件。", color = Muted, fontSize = 12.sp)
            }
        }
    }
}

private fun formatDuration(durationMs: Long): String {
    val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "%d:%02d".format(minutes, seconds)
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> String.format("%.2f GB", bytes / (1024.0 * 1024 * 1024))
    bytes >= 1024L * 1024 -> String.format("%.1f MB", bytes / (1024.0 * 1024))
    bytes >= 1024L -> String.format("%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}
