package com.linksaver.app

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Build
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.linksaver.app.domain.LinkAnalyzer
import com.linksaver.app.domain.LinkType
import com.linksaver.app.domain.MediaCandidate
import com.linksaver.app.domain.MediaKind
import com.linksaver.app.domain.WatermarkStatus
import com.linksaver.app.download.DownloadRepository
import com.linksaver.app.parser.DouyinNativeParser
import com.linksaver.app.parser.HelloTikWebActivity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val Forest = Color(0xFF148B6D)
private val Ink = Color(0xFF20332E)
private val Muted = Color(0xFF75847E)
private val Page = Color(0xFFF5F7F6)

class MainActivity : ComponentActivity() {
    private var sharedText by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sharedText = extractIncomingText(intent)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 8101)
        }
        setContent {
            MaterialTheme(
                colorScheme = MaterialTheme.colorScheme.copy(
                    primary = Forest,
                    secondary = Color(0xFF2F7662),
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LinkSaverApp(sharedText: String) {
    val context = LocalContext.current
    val downloads = remember { DownloadRepository(context.applicationContext) }
    var input by rememberSaveable { mutableStateOf(sharedText) }
    var status by rememberSaveable { mutableStateOf("粘贴平台分享链接，或从其他 APP 分享到 LinkSaver。") }
    var candidates by remember { mutableStateOf<List<MediaCandidate>>(emptyList()) }
    var resultTitle by rememberSaveable { mutableStateOf("") }
    var resultAuthor by rememberSaveable { mutableStateOf("") }
    var resultCoverUrl by rememberSaveable { mutableStateOf("") }
    var resultDurationMs by rememberSaveable { mutableStateOf(-1L) }
    var activeTab by rememberSaveable { mutableStateOf(0) }
    var tasks by remember { mutableStateOf(downloads.tasks()) }
    var isParsing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(sharedText) {
        if (sharedText.isNotBlank()) {
            input = sharedText
            activeTab = 0
            status = "已接收到其他 APP 分享的内容，可以开始解析。"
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



    Scaffold(
        containerColor = Page,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("LinkSaver", color = Ink, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp)
                        Text("链接媒体保存", color = Muted, fontSize = 11.sp)
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = Color.White) {
                val labels = listOf("首页", "下载", "媒体库", "设置")
                val icons = listOf("⌂", "↓", "▧", "⚙")
                labels.forEachIndexed { index, label ->
                    NavigationBarItem(
                        selected = activeTab == index,
                        onClick = { activeTab = index },
                        icon = { Text(icons[index], fontSize = 20.sp) },
                        label = { Text(label, fontSize = 11.sp) }
                    )
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (activeTab) {
                0 -> HomeScreen(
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
                                if (analysis.platform?.name == "DOUYIN") {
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
                                                "\n详情来源：api.amemv.com"
                                        } catch (error: Exception) {
                                            candidates = emptyList()
                                            status = error.message ?: "抖音公开接口解析失败；没有打开访客页面。"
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
                    onDownload = { candidate ->
                        runCatching { downloads.enqueue(candidate, candidate.referer) }
                            .onSuccess {
                                val folder = when (candidate.kind) {
                                    MediaKind.IMAGE -> "Pictures"
                                    MediaKind.AUDIO -> "Music"
                                    else -> "Movies"
                                }
                                status = "已加入下载队列：$folder/LinkSaver。可在「下载」页查看进度。"
                                tasks = downloads.tasks()
                            }
                            .onFailure { status = "下载任务创建失败：${it.message}" }
                    }
                )
                1 -> DownloadListScreen("下载任务", tasks, downloads, onRefresh = { tasks = downloads.tasks() })
                2 -> DownloadListScreen("本地媒体", tasks, downloads, onRefresh = { tasks = downloads.tasks() }, libraryMode = true)
                else -> SettingsScreen()
            }
        }
    }
}

@Composable
private fun HomeScreen(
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
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF164B40)),
                shape = RoundedCornerShape(22.dp)
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("SMART MEDIA SAVER", color = Color(0xFFB7E9D7), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Text("保存喜欢的视频与图片", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 23.sp)
                    Text("粘贴分享文案，点击解析；抖音结果直接在本页展示，无需打开访客网页。", color = Color(0xFFD8EEE5), fontSize = 12.sp)
                    OutlinedTextField(
                        value = input,
                        onValueChange = onInput,
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                        maxLines = 5,
                        placeholder = { Text("粘贴抖音、小红书、B站等平台分享文案或媒体直链…") },
                        shape = RoundedCornerShape(14.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onPaste, modifier = Modifier.weight(1f)) { Text("粘贴链接") }
                        Button(onClick = onParse, enabled = !isParsing, modifier = Modifier.weight(1.2f)) { Text(if (isParsing) "解析中…" else "识别并解析") }
                    }
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("当前状态", fontWeight = FontWeight.Bold, color = Ink)
                    Text(status, color = Muted, fontSize = 12.sp)
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("首批平台", color = Ink, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("抖音", "小红书", "哔哩哔哩", "微博", "快手").forEach { name ->
                        Surface(color = Color.White, shape = RoundedCornerShape(12.dp)) {
                            Text(name, modifier = Modifier.padding(horizontal = 9.dp, vertical = 8.dp), color = Ink, fontSize = 10.sp)
                        }
                    }
                }
                Text("抖音使用原生 HTTPS 请求读取公开作品详情，其他平台仍使用实验性解析入口。各平台公开接口可能受地区、作品权限或平台调整影响。", color = Muted, fontSize = 10.sp)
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
                    CandidateCard(candidate = candidate, qualityLabel = label, onDownload = { onDownload(candidate) })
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
                    CandidateCard(candidate = candidate, qualityLabel = "作品公开音轨", onDownload = { onDownload(candidate) })
                }
            }

            if (imageItems.isNotEmpty()) {
                item { Text("图片 / 封面", color = Ink, fontWeight = FontWeight.Bold) }
                items(imageItems, key = { "image_${it.url}" }) { candidate ->
                    CandidateCard(candidate = candidate, qualityLabel = "图片资源", onDownload = { onDownload(candidate) })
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
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text("$typeLabel · $qualityLabel", color = Ink, fontWeight = FontWeight.Bold)
                Text(if (candidate.kind == MediaKind.VIDEO) candidate.resolutionLabel else candidate.fileExtension.uppercase(), color = Forest, fontWeight = FontWeight.Bold)
            }
            Text(candidate.detailLabel, color = Muted, fontSize = 11.sp)
            if (candidate.hasAudio == false && candidate.kind == MediaKind.VIDEO) {
                Text("此视频资源未标记包含音轨", color = Muted, fontSize = 10.sp)
            }
            if (markedWatermark) {
                Text("平台数据标记此资源可能带水印；仍可下载。此标记只作提示，不影响下载入口。", color = Color(0xFFB45A32), fontSize = 11.sp)
            }
            Button(onClick = onDownload, modifier = Modifier.fillMaxWidth()) { Text(actionLabel) }
        }
    }
}

@Composable
private fun DownloadListScreen(
    title: String,
    tasks: List<DownloadRepository.Task>,
    repository: DownloadRepository,
    onRefresh: () -> Unit,
    libraryMode: Boolean = false
) {
    val visibleTasks = if (libraryMode) tasks.filter { it.status == "已完成" } else tasks
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
            LazyColumn(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                items(visibleTasks, key = { it.id }) { task ->
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                Text(task.title, color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                Text(task.status, color = if (task.status == "已完成") Forest else Muted, fontSize = 10.sp)
                            }
                            if (task.totalBytes > 0) {
                                androidx.compose.material3.LinearProgressIndicator(progress = { task.progress / 100f }, modifier = Modifier.fillMaxWidth())
                                Text("${task.progress}% · ${formatBytes(task.downloadedBytes)} / ${formatBytes(task.totalBytes)}", color = Muted, fontSize = 10.sp)
                            }
                            if (task.status == "已完成" && task.localUri != null) {
                                TextButton(onClick = { repository.openTask(task) }) { Text("打开文件") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsScreen() {
    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("设置与说明", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("LinkSaver Android 1.3.1 实验版", fontWeight = FontWeight.Bold, color = Ink)
                Text("抖音解析采用 Android 原生 HTTPS 请求：桌面/移动 UA 双路展开短链，依次尝试网页详情、旧 iteminfo、App 详情及分享页 SSR 数据，兼容 aweme_detail 与 item_list 返回结构。结果直接显示在 LinkSaver，不启动 WebView、不打开访客页。", color = Muted, fontSize = 12.sp)
                Divider()
                Text("隐私", fontWeight = FontWeight.Bold, color = Ink)
                Text("抖音解析只请求公开详情数据，不导入抖音登录 Cookie，不伪造签名或绕过验证码。若接口受限，会在本页给出失败阶段和 HTTP/响应形态，不会回退到访客网页。", color = Muted, fontSize = 12.sp)
                Divider()
                Text("平台支持", fontWeight = FontWeight.Bold, color = Ink)
                Text("当前实验重点是抖音单条公开视频：短链展开、公开详情请求、bit_rate 多画质提取和媒体响应检查。小红书、B站、微博和快手暂未完成同等级原生解析。", color = Muted, fontSize = 12.sp)
                Divider()
                Text("更新方式", fontWeight = FontWeight.Bold, color = Ink)
                Text("当前版本尚未接入在线更新；新版需手动安装。后续可通过 HTTPS 版本清单检查更新，并由 Android 系统确认安装。", color = Muted, fontSize = 12.sp)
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
