package com.linksaver.app

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Build
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import com.linksaver.app.parser.GuestWebResolverActivity
import com.linksaver.app.parser.HelloTikWebActivity
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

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
    var resultPageUrl by rememberSaveable { mutableStateOf("") }
    var activeTab by rememberSaveable { mutableStateOf(0) }
    var tasks by remember { mutableStateOf(downloads.tasks()) }

    val douyinResolverLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        val rawCandidates = data?.getStringExtra(GuestWebResolverActivity.EXTRA_CANDIDATES_JSON).orEmpty()
        val parsedCandidates = runCatching {
            val array = JSONArray(rawCandidates)
            (0 until array.length()).mapNotNull { index ->
                MediaCandidate.fromJson(array.optJSONObject(index) ?: JSONObject())
            }
        }.getOrDefault(emptyList())

        resultTitle = data?.getStringExtra(GuestWebResolverActivity.EXTRA_TITLE).orEmpty()
        resultAuthor = data?.getStringExtra(GuestWebResolverActivity.EXTRA_AUTHOR).orEmpty()
        resultCoverUrl = data?.getStringExtra(GuestWebResolverActivity.EXTRA_COVER_URL).orEmpty()
        resultDurationMs = data?.getLongExtra(GuestWebResolverActivity.EXTRA_DURATION_MS, -1L) ?: -1L
        resultPageUrl = data?.getStringExtra(GuestWebResolverActivity.EXTRA_PAGE_URL).orEmpty()

        val baseMessage = data?.getStringExtra(GuestWebResolverActivity.EXTRA_MESSAGE)
            ?: data?.getStringExtra(GuestWebResolverActivity.EXTRA_ERROR)
            ?: "抖音解析未返回结果。"
        val diagnostics = runCatching {
            JSONObject(data?.getStringExtra(GuestWebResolverActivity.EXTRA_DIAGNOSTICS).orEmpty())
        }.getOrNull()
        val diagnosticSummary = diagnostics?.let {
            val header = "诊断：JSON ${it.optInt("jsonResponses")}、详情响应 ${it.optInt("detailResponses")}、候选 ${it.optInt("rawVideoCandidates")}、通过探测 ${it.optInt("probePassed")}、失败 ${it.optInt("probeFailed")}。"
            val watermark = "水印分类：明确无水印 ${it.optInt("watermarkClear")}、未知 ${it.optInt("watermarkUnknown")}、标记有水印 ${it.optInt("watermarkMarked")}。"
            val summary = it.optJSONArray("candidateSummary")
            val details = buildList {
                if (summary != null) {
                    for (index in 0 until minOf(summary.length(), 8)) {
                        val item = summary.optJSONObject(index) ?: continue
                        add("${item.optString("source")} · ${item.optString("watermark")} · ${item.optString("resolution")} · ${item.optString("host")}")
                    }
                }
            }
            (listOf(header, watermark) + details).joinToString("\\n")
        }.orEmpty()
        val errors = data?.getStringExtra(GuestWebResolverActivity.EXTRA_ERRORS).orEmpty()

        candidates = if (result.resultCode == Activity.RESULT_OK) parsedCandidates else emptyList()
        status = listOf(baseMessage, diagnosticSummary, errors).filter { it.isNotBlank() }.joinToString("\n")
    }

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
                                resultPageUrl = ""
                                status = "已识别直链。请选择下载。"
                            }
                            LinkType.PLATFORM_SHARE -> {
                                candidates = emptyList()
                                resultTitle = ""
                                resultAuthor = ""
                                resultCoverUrl = ""
                                resultDurationMs = -1L
                                resultPageUrl = ""
                                if (analysis.platform?.name == "DOUYIN") {
                                    status = "正在访问抖音公开作品页，捕获详情数据并验证视频源（不经过 HelloTik）。"
                                    douyinResolverLauncher.launch(
                                        Intent(context, GuestWebResolverActivity::class.java)
                                            .putExtra(GuestWebResolverActivity.EXTRA_SHARE_TEXT, input)
                                    )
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
                    Text("粘贴分享文案，点击解析，查看作品信息、清晰度与音频选项。", color = Color(0xFFD8EEE5), fontSize = 12.sp)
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
                        Button(onClick = onParse, modifier = Modifier.weight(1.2f)) { Text("识别并解析") }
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
                Text("通过分享或粘贴进入各平台公开页面，尝试读取页面正常公开返回的媒体信息。各平台页面结构和可访问范围不同，解析结果以实际返回为准。", color = Muted, fontSize = 10.sp)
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
            val eligibleVideos = videoItems.filter { it.watermark != WatermarkStatus.PLATFORM_MARKED_WATERMARKED }
            val highestVideo = eligibleVideos.firstOrNull()
            val smallestVideo = eligibleVideos.lastOrNull()

            if (videoItems.isNotEmpty()) {
                item { Text("视频清晰度", color = Ink, fontWeight = FontWeight.Bold) }
                items(videoItems, key = { it.url }) { candidate ->
                    val label = when {
                        candidate.watermark == WatermarkStatus.PLATFORM_MARKED_WATERMARKED -> "平台标记带水印"
                        candidate == highestVideo && eligibleVideos.size > 1 -> "最高画质"
                        candidate == smallestVideo && eligibleVideos.size > 1 -> "省流 / 小体积"
                        else -> "可选画质"
                    }
                    CandidateCard(candidate = candidate, qualityLabel = label, onDownload = { onDownload(candidate) })
                }
                if (eligibleVideos.size > 1) {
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
                Text("平台字段明确标记带水印，不作为无水印版本提供。", color = Color(0xFFB45A32), fontSize = 11.sp)
            } else {
                Button(onClick = onDownload, modifier = Modifier.fillMaxWidth()) { Text(actionLabel) }
            }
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
                Text("LinkSaver Android 1.1.0 实验版", fontWeight = FontWeight.Bold, color = Ink)
                Text("抖音解析已改为访问抖音自己的公开作品页，捕获页面正常请求返回的作品详情数据，再提取并探测视频候选地址；不再跳转 HelloTik。其他平台仍是实验性入口，尚未完成原生解析。", color = Muted, fontSize = 12.sp)
                Divider()
                Text("隐私", fontWeight = FontWeight.Bold, color = Ink)
                Text("抖音解析当前使用未登录公开页面会话，不导入其他 APP 的登录 Cookie；不会伪造签名、绕过验证码或访问受限作品。页面请求由抖音自己完成，媒体地址会先做 Range 响应检查。", color = Muted, fontSize = 12.sp)
                Divider()
                Text("平台支持", fontWeight = FontWeight.Bold, color = Ink)
                Text("当前实验重点是抖音单条公开视频：作品页数据捕获、bit_rate 多画质候选提取、真实媒体响应探测。小红书、B站、微博和快手暂未完成同等级原生解析。", color = Muted, fontSize = 12.sp)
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
