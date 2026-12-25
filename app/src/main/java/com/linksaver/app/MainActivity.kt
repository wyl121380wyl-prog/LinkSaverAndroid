package com.linksaver.app

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Build
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.linksaver.app.domain.CandidateSelector
import com.linksaver.app.domain.LinkAnalyzer
import com.linksaver.app.domain.LinkType
import com.linksaver.app.domain.MediaCandidate
import com.linksaver.app.domain.MediaKind
import com.linksaver.app.domain.WatermarkStatus
import com.linksaver.app.download.DownloadRepository
import com.linksaver.app.parser.GuestWebResolverActivity
import kotlinx.coroutines.delay
import org.json.JSONArray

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
    var activeTab by rememberSaveable { mutableStateOf(0) }
    var tasks by remember { mutableStateOf(downloads.tasks()) }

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

    val resolverLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        val raw = data?.getStringExtra(GuestWebResolverActivity.EXTRA_CANDIDATES_JSON).orEmpty()
        val parsed = runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { MediaCandidate.fromJson(arr.optJSONObject(it) ?: return@mapNotNull null) }
        }.getOrDefault(emptyList())

        // Pick one eligible source automatically. A Douyin /video/ route must not
        // fall back to a poster or profile image if no actual video stream was found.
        val pageUrl = data?.getStringExtra(GuestWebResolverActivity.EXTRA_PAGE_URL)
        val platform = LinkAnalyzer.analyze(input).platform
        val selected = CandidateSelector.bestForPage(parsed, platform, pageUrl)
        val eligible = parsed.filter { it.watermark != WatermarkStatus.PLATFORM_MARKED_WATERMARKED }
        val isDouyinVideoPage = platform == com.linksaver.app.domain.Platform.DOUYIN &&
            pageUrl.orEmpty().contains(Regex("/video/\\d+"))
        val baseMessage = data?.getStringExtra(GuestWebResolverActivity.EXTRA_MESSAGE)
            ?: data?.getStringExtra(GuestWebResolverActivity.EXTRA_ERROR)
            ?: "未从公开页面中发现可下载的媒体资源。"
        val diagnostics = data?.getStringExtra(GuestWebResolverActivity.EXTRA_DIAGNOSTICS)

        candidates = emptyList()
        activeTab = 0
        if (selected == null) {
            status = when {
                parsed.isNotEmpty() && eligible.isEmpty() ->
                    "已找到媒体地址，但平台明确标记为带水印；为避免误下载，没有自动加入队列。"
                isDouyinVideoPage && eligible.none { it.kind == MediaKind.VIDEO } ->
                    "只发现封面或图片，没有找到视频播放流；为避免把封面误当视频下载，本次未下载。"
                !diagnostics.isNullOrBlank() -> "$baseMessage\n诊断信息：$diagnostics"
                else -> baseMessage
            }
        } else {
            val watermarkNote = when (selected.watermark) {
                WatermarkStatus.PLATFORM_MARKED_CLEAR -> "平台字段标记无水印，尚未做画面级验证"
                WatermarkStatus.UNKNOWN -> "水印状态未知"
                WatermarkStatus.PLATFORM_MARKED_WATERMARKED -> "平台标记带水印"
            }
            status = "已解析到${selected.kind.label}（$watermarkNote），正在自动下载…"
            runCatching {
                downloads.enqueue(selected, pageUrl)
            }.onSuccess {
                tasks = downloads.tasks()
                status = "解析成功，已自动加入下载队列。可在「下载」页查看进度。$watermarkNote"
            }.onFailure {
                status = "已解析到媒体资源，但自动下载失败：${it.message}"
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
                                val candidate = MediaCandidate(
                                    url = analysis.url!!,
                                    kind = kind,
                                    sourceField = "direct-link",
                                    watermark = WatermarkStatus.UNKNOWN
                                )
                                candidates = emptyList()
                                status = "已识别${kind.label}直链，正在自动下载…"
                                runCatching { downloads.enqueue(candidate) }
                                    .onSuccess {
                                        tasks = downloads.tasks()
                                        status = "已识别直链，已自动加入下载队列。水印状态未知。"
                                    }
                                    .onFailure { status = "自动下载失败：${it.message}" }
                            }
                            LinkType.PLATFORM_SHARE -> {
                                candidates = emptyList()
                                status = "正在后台解析${analysis.platform?.label}分享内容，成功后自动下载… (不会显示网页)"
                                resolverLauncher.launch(
                                    Intent(context, GuestWebResolverActivity::class.java)
                                        .putExtra(GuestWebResolverActivity.EXTRA_SHARE_TEXT, input)
                                )
                            }
                            else -> {
                                candidates = emptyList()
                                status = analysis.message
                            }
                        }
                    },
                    onDownload = { candidate ->
                        runCatching { downloads.enqueue(candidate) }
                            .onSuccess { status = "已加入系统下载队列。文件会保存到手机的 ${if (candidate.kind == MediaKind.IMAGE) "Pictures" else "Movies"}/LinkSaver。" }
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
                    Text("粘贴分享文案，点击一次，自动识别媒体并下载到手机。", color = Color(0xFFD8EEE5), fontSize = 12.sp)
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
            item { Text("解析到的媒体资源（${candidates.size}）", color = Ink, fontWeight = FontWeight.Bold) }
            items(candidates) { candidate ->
                CandidateCard(candidate = candidate, onDownload = { onDownload(candidate) })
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
private fun CandidateCard(candidate: MediaCandidate, onDownload: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text(if (candidate.kind == MediaKind.VIDEO) "视频资源" else "图片资源", color = Ink, fontWeight = FontWeight.Bold)
                Text(candidate.resolutionLabel, color = Forest, fontWeight = FontWeight.Bold)
            }
            Text(candidate.detailLabel, color = Muted, fontSize = 11.sp)
            Text("来源字段：${candidate.sourceField}", color = Muted, fontSize = 10.sp)
            Button(onClick = onDownload, modifier = Modifier.fillMaxWidth()) { Text("下载此资源") }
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
                Text("LinkSaver Android 1.0", fontWeight = FontWeight.Bold, color = Ink)
                Text("分享文案解析、公开页面媒体识别和直接媒体下载均在手机本地执行。后台解析不显示访客网页；下载由 Android 系统 DownloadManager 执行。", color = Muted, fontSize = 12.sp)
                Divider()
                Text("隐私", fontWeight = FontWeight.Bold, color = Ink)
                Text("解析器使用新的临时访客页面，不要求输入平台账号密码，不导入用户账号 Cookie。", color = Muted, fontSize = 12.sp)
                Divider()
                Text("平台支持", fontWeight = FontWeight.Bold, color = Ink)
                Text("抖音使用专用作品详情媒体字段提取；其他平台目前仍使用公开页面候选提取。平台页面结构变化可能影响成功率，尚需逐平台真机验证。", color = Muted, fontSize = 12.sp)
                Divider()
                Text("水印与使用权", fontWeight = FontWeight.Bold, color = Ink)
                Text("只选择平台正常公开提供且允许下载的资源。水印状态未知时如实显示；不擦除、裁切或覆盖其他创作者的署名。需要无水印原片时，请使用创作者提供或授权的原始文件。", color = Muted, fontSize = 12.sp)
            }
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> String.format("%.2f GB", bytes / (1024.0 * 1024 * 1024))
    bytes >= 1024L * 1024 -> String.format("%.1f MB", bytes / (1024.0 * 1024))
    bytes >= 1024L -> String.format("%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}
