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
                                } else if (analysis.platform?.name == "DOUYIN") {
                                    isParsing = true
                                    status = "正在通过抖音公开详情接口解析作品，不打开抖音访客页面…"
                                    scope.launch {
                                        try {
                                            val result = DouyinNativeParser.parse(input)
                                            resultTitle = result.title
                                            resultAuthor = result.author
                                            resultCoverUrl = result.coverUrl
                                            resultDurationMs = result.durationMs
                                            candidates = result.candidates
                                            status = result.message +
                                                "\n作品 ID：" + result.awemeId +
                                                "\n详情来源：" + result.detailEndpoint
                                        } catch (error: Exception) {
                                            candidates = emptyList()
                                            status = error.message ?: "抖音公开接口解析失败；没有打开抖音访客页面。"
                                        } finally {
                                            isParsing = false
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
    var deleteTarget by remember { mutableStateOf<DownloadRepository.Task?>(null) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    Column(
        Modifier.fillMaxSize().padding(start = 16.dp, top = 98.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Column {
                Text(title, color = Ink, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                Text(if (libraryMode) "已保存文件记录" else "后台下载任务与进度", color = Muted, fontSize = 11.sp)
            }
            TextButton(onClick = onRefresh) { Text("刷新") }
        }
        if (visibleTasks.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(if (libraryMode) "还没有已完成的本地媒体" else "还没有下载记录", color = Muted)
            }
        } else {
            LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(9.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 132.dp)
            ) {
                items(visibleTasks, key = { it.id }) { task ->
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                task.title,
                                color = Ink,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                modifier = Modifier.fillMaxWidth(),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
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
                                    },
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            if (task.status.startsWith("失败")) {
                                val failureReason = task.status
                                    .removePrefix("失败：")
                                    .removePrefix("失败:")
                                    .removePrefix("失败")
                                    .trimStart(' ', '：', ':', '（', '(')
                                    .trimEnd('）', ')')
                                if (failureReason.isNotBlank()) {
                                    Text(
                                        failureReason,
                                        color = Color(0xFF9D4545),
                                        fontSize = 11.sp,
                                        lineHeight = 16.sp,
                                        modifier = Modifier.fillMaxWidth(),
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    GlassFileActionButton(
                                        label = "删除失败任务",
                                        destructive = true,
                                        onClick = { deleteError = null; deleteTarget = task }
                                    )
                                }
                            }
                            if (task.totalBytes > 0) {
                                androidx.compose.material3.LinearProgressIndicator(progress = { task.progress / 100f }, modifier = Modifier.fillMaxWidth())
                                Text("${task.progress}% · ${formatBytes(task.downloadedBytes)} / ${formatBytes(task.totalBytes)}", color = Muted, fontSize = 10.sp)
                            }
                            if (task.status == "已完成" && task.localUri != null) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.End),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    GlassFileActionButton(
                                        label = "打开文件",
                                        onClick = { repository.openTask(task) }
                                    )
                                    GlassFileActionButton(
                                        label = "删除文件",
                                        destructive = true,
                                        onClick = { deleteError = null; deleteTarget = task }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    deleteTarget?.let { task ->
        val failedTask = task.status.startsWith("失败")
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = {
                Text(
                    if (failedTask) "删除失败任务？" else "删除本地文件？",
                    color = Ink,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        if (failedTask) "将从下载记录中移除此失败任务，不会删除设备上的其他文件。"
                        else "将从设备存储中永久删除：",
                        color = Muted
                    )
                    Text(task.title, color = Ink, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (failedTask) "删除后该失败记录不会再显示。"
                        else "删除后无法通过 LinkSaver 恢复。",
                        color = Muted,
                        fontSize = 12.sp
                    )
                    deleteError?.let { Text(it, color = Color(0xFFB33A3A), fontSize = 12.sp) }
                }
            },
            confirmButton = {
                GlassFileActionButton(
                    label = "确认删除",
                    destructive = true,
                    onClick = {
                        val deleted = if (failedTask) {
                            repository.deleteFailedTask(task)
                        } else {
                            repository.deleteTask(task)
                        }
                        if (deleted) {
                            deleteTarget = null
                            onRefresh()
                        } else {
                            deleteError = "删除失败，文件可能已被移动、删除或系统拒绝访问。"
                            onRefresh()
                        }
                    }
                )
            },
            dismissButton = {
                GlassFileActionButton(label = "取消", onClick = { deleteTarget = null })
            },
            containerColor = Color(0xFFF7F9FF),
            shape = RoundedCornerShape(24.dp)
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
