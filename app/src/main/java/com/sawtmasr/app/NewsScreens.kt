package com.sawtmasr.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private const val AUTO_REFRESH_MS = 5 * 60 * 1000L

/** "أحدث الأخبار": the live list. One TalkBack stop per story, with read + listen actions. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewsFeedScreen(
    settings: Settings,
    onBack: () -> Unit,
    onOpen: (Story) -> Unit,
    onListen: (Story) -> Unit,
    onAnnounce: (String) -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var stories by remember { mutableStateOf(NewsRepository.loadCached(ctx)) }
    var busy by remember { mutableStateOf(false) }
    var failures by remember { mutableStateOf<List<String>>(emptyList()) }
    var status by remember {
        mutableStateOf(if (stories.isEmpty()) "بنجيب أحدث الأخبار…" else "الأخبار المحفوظة من آخر تحديث.")
    }
    BackHandler { onBack() }

    suspend fun refresh(announceNew: Boolean) {
        if (busy) return
        busy = true
        val before = stories.map { it.link }.toSet()
        try {
            val snap = NewsRepository.refresh(ctx, settings)
            stories = snap.stories
            failures = snap.failures
            val added = snap.stories.count { it.link !in before }
            status = when {
                snap.stories.isEmpty() -> "مفيش أخبار دلوقتي. اتأكد من النت."
                added > 0 && announceNew -> "وصل $added خبر جديد."
                else -> "آخر تحديث: ${newsTime(snap.fetchedAt)} • ${snap.stories.size} خبر."
            }
            if (announceNew && added > 0) onAnnounce("وصل $added خبر جديد.")
        } catch (e: Exception) {
            status = "التحديث فشل: ${e.message}"
        } finally { busy = false }
    }

    LaunchedEffect(Unit) { refresh(false) }
    LaunchedEffect(Unit) {
        while (true) { delay(AUTO_REFRESH_MS); refresh(true) }
    }

    Scaffold(topBar = {
        TopAppBar(title = { Text("أحدث الأخبار") }, navigationIcon = {
            IconButton(onClick = onBack, modifier = Modifier.size(52.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
            }
        }, actions = {
            IconButton(onClick = { scope.launch { refresh(false) } },
                enabled = !busy, modifier = Modifier.size(52.dp)) {
                Icon(Icons.Filled.Refresh, contentDescription = "حدّث الأخبار")
            }
        })
    }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(status, style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    failures.take(2).forEach {
                        Text(it, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            if (stories.isEmpty() && !busy) item {
                Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("مفيش أخبار لسه", style = MaterialTheme.typography.titleLarge)
                        Text("دوس زر التحديث فوق، أو اتأكد إن فيه مصدر مفعّل في الإعدادات.",
                            style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            items(stories) { story ->
                StoryRow(story = story, onOpen = { onOpen(story) }, onListen = { onListen(story) })
            }
            item { Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars)) }
        }
    }
}

@Composable
private fun StoryRow(story: Story, onOpen: () -> Unit, onListen: () -> Unit) {
    val meta = buildString {
        append(story.source)
        if (story.publishedAt > 0) append(" • ").append(newsTime(story.publishedAt))
    }
    Card(
        Modifier.fillMaxWidth()
            .clickable(onClick = onOpen)
            .semantics(mergeDescendants = true) {
                customActions = listOf(
                    CustomAccessibilityAction("اسمع ملخص الخبر") { onListen(); true },
                    CustomAccessibilityAction("افتح الخبر كامل") { onOpen(); true }
                )
            },
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(story.title, style = MaterialTheme.typography.titleMedium,
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(meta, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(8.dp))
            IconButton(onClick = onListen, modifier = Modifier.size(52.dp)) {
                Icon(Icons.Filled.PlayCircle, contentDescription = "اسمع ملخص الخبر")
            }
        }
    }
}

/** One story: read it here, listen to a spoken summary, or open the original. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewsDetailScreen(
    story: Story,
    summary: String,
    summaryBusy: Boolean,
    summaryStatus: String,
    summaryError: String,
    onBack: () -> Unit,
    onListen: () -> Unit,
    onOpenBrowser: () -> Unit,
    onShare: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var articleText by remember(story.link) { mutableStateOf("") }
    var articleBusy by remember(story.link) { mutableStateOf(false) }
    var articleError by remember(story.link) { mutableStateOf("") }
    BackHandler { onBack() }

    fun readArticle() {
        if (articleBusy || articleText.isNotBlank()) return
        if (story.link.isBlank()) { articleError = "الخبر ده مفيش له لينك."; return }
        articleBusy = true; articleError = ""
        scope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    ArticleExtractor.extractFromHtml(Net.getHtml(story.link))
                }
                if (text.length < 200) articleError = "مقدرناش نقرا الخبر من الصفحة. افتحه في المتصفح."
                else articleText = text
            } catch (e: Exception) {
                articleError = "مقدرناش نجيب الخبر: ${e.message}"
            } finally { articleBusy = false }
        }
    }

    Scaffold(topBar = {
        TopAppBar(title = { Text("الخبر") }, navigationIcon = {
            IconButton(onClick = onBack, modifier = Modifier.size(52.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
            }
        }, actions = {
            IconButton(onClick = onShare, modifier = Modifier.size(52.dp)) {
                Icon(Icons.Filled.Share, contentDescription = "شارك الخبر")
            }
        })
    }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(story.title, style = MaterialTheme.typography.headlineSmall)
                    Text(
                        buildString {
                            append(story.source)
                            if (story.publishedAt > 0) append(" • ").append(newsTime(story.publishedAt))
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                Button(onClick = onListen, enabled = !summaryBusy,
                    modifier = Modifier.fillMaxWidth().height(64.dp)) {
                    Icon(if (summaryBusy) Icons.Filled.HourglassTop else Icons.Filled.PlayArrow,
                        contentDescription = null, Modifier.size(26.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(if (summaryBusy) "بنجهز الملخص…" else "اسمع ملخص الخبر",
                        style = MaterialTheme.typography.titleMedium)
                }
                if (summaryStatus.isNotBlank())
                    Text(summaryStatus, Modifier.padding(top = 8.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodyMedium)
                if (summaryError.isNotBlank())
                    Text(summaryError, Modifier.padding(top = 6.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error)
                if (summary.isNotBlank()) {
                    Text("ملخص الخبر", Modifier.padding(top = 14.dp),
                        style = MaterialTheme.typography.titleMedium)
                    Text(summary, Modifier.padding(top = 4.dp),
                        style = MaterialTheme.typography.bodyLarge)
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { readArticle() }, enabled = !articleBusy,
                        modifier = Modifier.weight(1f).height(56.dp)) {
                        Icon(Icons.Filled.Article, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (articleText.isBlank()) "اقرأ الخبر" else "اتقرأ")
                    }
                    OutlinedButton(onClick = onOpenBrowser,
                        modifier = Modifier.weight(1f).height(56.dp)) {
                        Icon(Icons.Filled.OpenInNew, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("في المتصفح")
                    }
                }
                if (articleBusy) {
                    Text("بنقرا الخبر…", Modifier.padding(top = 8.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodyMedium)
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
                }
                if (articleError.isNotBlank())
                    Text(articleError, Modifier.padding(top = 8.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error)
            }
            if (story.description.isNotBlank()) item {
                Text(story.description, style = MaterialTheme.typography.bodyLarge)
            }
            if (articleText.isNotBlank()) item {
                Text("نص الخبر", style = MaterialTheme.typography.titleMedium)
                Text(articleText, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyLarge)
            }
            item { Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars)) }
        }
    }
}

internal fun newsTime(ms: Long): String {
    if (ms <= 0) return ""
    val f = SimpleDateFormat("d MMM، h:mm a", Locale.of("ar", "EG"))
    f.timeZone = TimeZone.getTimeZone("Africa/Cairo")
    return f.format(Date(ms))
}
