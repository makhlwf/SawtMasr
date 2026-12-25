package com.sawtmasr.app

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp

/**
 * Latest-news screen (v1.1.0, requested in the friend's review): the newest
 * items from the enabled sources as they appear, newest first. Each item is
 * ONE TalkBack stop (headline, source, section, age, action hint) that opens
 * the article for reading, followed by one clearly labelled button that
 * plays a voice summary of just that item. Pure logic lives in
 * [LatestNewsLogic] so it is unit-testable.
 */
object LatestNewsLogic {

    /**
     * Newest first, blocked keywords removed, near-duplicate copies of the
     * same story collapsed to the newest one. No follow/governorate boost
     * here — this list is strictly chronological. Items with unknown dates
     * keep their feed order after the dated ones.
     */
    fun prepare(stories: List<Story>, blockKeywords: List<String>, cap: Int = 60,
                dedupe: Boolean = true, sensitivity: Double = 0.55): List<Story> {
        val kept = KeywordFilter.apply(stories, emptyList(), blockKeywords, "")
        val sorted = kept.sortedWith(compareByDescending<Story> { it.publishedAt })
        return (if (dedupe) Dedupe.dedupe(sorted, perTopicCap = Int.MAX_VALUE,
            sensitivity = sensitivity) else sorted).take(cap)
    }

    /** Spoken age of a story in the UI language. Pure — unit-testable. */
    fun relativeTime(publishedAt: Long, now: Long,
                     lang: String = UiLang.current): String {
        if (lang == "en") {
            if (publishedAt <= 0) return "publication time unknown"
            val diffSec = (now - publishedAt) / 1000
            if (diffSec < 60) return "moments ago"
            val min = diffSec / 60
            if (min < 60) return if (min == 1L) "1 minute ago" else "$min minutes ago"
            val hours = min / 60
            if (hours < 24) return if (hours == 1L) "1 hour ago" else "$hours hours ago"
            val days = hours / 24
            return if (days == 1L) "1 day ago" else "$days days ago"
        }
        return relativeTimeAr(publishedAt, now)
    }

    /** Spoken Arabic age of a story, e.g. "منذ 20 دقيقة". Pure — unit-testable. */
    fun relativeTimeAr(publishedAt: Long, now: Long): String {
        if (publishedAt <= 0) return "وقت النشر مش معروف"
        val diffSec = (now - publishedAt) / 1000
        if (diffSec < 60) return "منذ لحظات"
        val min = diffSec / 60
        if (min < 60) return when (min) {
            1L -> "منذ دقيقة"
            2L -> "منذ دقيقتين"
            in 3..10 -> "منذ $min دقائق"
            else -> "منذ $min دقيقة"
        }
        val hours = min / 60
        if (hours < 24) return when (hours) {
            1L -> "منذ ساعة"
            2L -> "منذ ساعتين"
            in 3..10 -> "منذ $hours ساعات"
            else -> "منذ $hours ساعة"
        }
        val days = hours / 24
        return when (days) {
            1L -> "منذ يوم"
            2L -> "منذ يومين"
            in 3..10 -> "منذ $days أيام"
            else -> "منذ $days يوم"
        }
    }

    /** The single TalkBack description for one list item. Pure — unit-testable. */
    fun itemDescription(story: Story, index: Int, total: Int, now: Long,
                        verboseSource: Boolean = true, verboseTime: Boolean = true,
                        verbosePosition: Boolean = true): String {
        val sb = StringBuilder()
        if (verbosePosition) sb.append(tr(
            "خبر ${index + 1} من $total: ", "Story ${index + 1} of $total: "))
        sb.append(story.title).append(". ")
        if (verboseSource) sb.append(tr(
            "المصدر: ${story.source}، قسم ${story.category}. ",
            "Source: ${story.source}, section ${story.category}. "))
        if (verboseTime) sb.append(relativeTime(story.publishedAt, now)).append(". ")
        sb.append(tr("افتحه عشان تقرا الخبر كامل.",
            "Open it to read the full story."))
        return sb.toString()
    }

    /**
     * Split article text into TalkBack-friendly paragraphs (about three
     * sentences each) so swiping reads it in digestible stops instead of one
     * giant block. Pure — unit-testable.
     */
    fun paragraphs(text: String): List<String> {
        val clean = text.replace(Regex("\\s+"), " ").trim()
        if (clean.isEmpty()) return emptyList()
        val sentences = clean.split(Regex("(?<=[.!؟…])\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
        if (sentences.size <= 3) return listOf(clean)
        return sentences.chunked(3).map { it.joinToString(" ") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LatestNewsScreen(
    stories: List<Story>, loading: Boolean, error: String, failures: List<String>,
    status: String, loadedAt: Long, listState: LazyListState, returnIndex: Int,
    summaryBusyLink: String, playingLink: String, playing: Boolean,
    verboseSource: Boolean = true, verboseTime: Boolean = true,
    verbosePosition: Boolean = true,
    onBack: () -> Unit, onRefresh: () -> Unit,
    onOpen: (Int, Story) -> Unit, onListen: (Story) -> Unit
) {
    BackHandler { onBack() }
    val itemFocus = remember { mutableMapOf<Int, FocusRequester>() }
    // Returning from an article: focus back on the opened item, after the
    // transition. First entry: heading focus via focusHeadingOnAppear.
    LaunchedEffect(Unit) {
        if (returnIndex >= 0) {
            kotlinx.coroutines.delay(380)
            try { itemFocus[returnIndex]?.requestFocus() }
            catch (e: Exception) { /* focus is best-effort */ }
        }
    }
    Scaffold(topBar = {
        TopAppBar(title = {
            Text(tr("آخر الأخبار", "Latest news"),
                if (returnIndex >= 0) Modifier.semantics { heading() }
                else Modifier.focusHeadingOnAppear("latest"))
        }, navigationIcon = {
            IconButton(onClick = onBack, Modifier.size(52.dp)
                .semantics { contentDescription =
                    tr("رجوع للشاشة الرئيسية", "Back to Home") }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
            }
        })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(status, style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                Button(onClick = onRefresh, enabled = !loading,
                    modifier = Modifier.fillMaxWidth().height(60.dp)
                        .semantics {
                            contentDescription = tr(
                                "حدّث آخر الأخبار من المصادر المفعّلة",
                                "Refresh latest news from enabled sources")
                            stateDescription = if (loading)
                                tr("جاري التحديث دلوقتي", "Refreshing now")
                                else if (loadedAt > 0) tr("آخر تحديث ${fmtTime(loadedAt)}",
                                    "Last updated ${fmtTime(loadedAt)}")
                                else tr("لسه مفيش تحديث", "Not updated yet")
                        },
                    shape = MaterialTheme.shapes.large) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, Modifier.size(26.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (loading) tr("بنحدّث الأخبار…", "Refreshing…")
                         else tr("حدّث الأخبار", "Refresh"),
                        style = MaterialTheme.typography.titleLarge)
                }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth()
                    .semantics { contentDescription =
                        tr("جاري جلب آخر الأخبار", "Fetching the latest news") })
            }
            LazyColumn(Modifier.fillMaxSize(), state = listState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (error.isNotBlank() && stories.isEmpty() && !loading) item {
                    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer)) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(tr("معرفناش نجيب الأخبار", "Couldn't fetch the news"),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.semantics { heading() })
                            Text(error, style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onErrorContainer)
                            Button(onClick = onRefresh, Modifier.fillMaxWidth().height(56.dp)) {
                                Icon(Icons.Filled.Replay, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text(tr("حاول تاني", "Try again"))
                            }
                        }
                    }
                }
                if (stories.isEmpty() && !loading && error.isBlank()) item {
                    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                        Column(Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Filled.Newspaper, contentDescription = null,
                                Modifier.size(52.dp), tint = MaterialTheme.colorScheme.primary)
                            Text(tr("مفيش أخبار معروضة لسه", "No news shown yet"),
                                style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.semantics { heading() })
                            Text(tr("دوس «حدّث الأخبار» فوق، وهنجيب أحدث أخبار المصادر المفعّلة، الأحدث الأول.",
                                "Tap Refresh above and we'll fetch the newest stories from your enabled sources, newest first."),
                                style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
                if (failures.isNotEmpty()) item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(tr("مصادر معرفناش نجيب منها المرة دي:",
                                "Sources we couldn't fetch this time:"),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.semantics { heading() })
                        failures.forEach {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.WarningAmber, contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(it, color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
                itemsIndexed(stories, key = { _, s -> "${s.link}|${s.title}" }) { i, s ->
                    val storyKey = s.link.ifBlank { s.title }
                    val busyThis = summaryBusyLink.isNotBlank() && summaryBusyLink == storyKey
                    val playingThis = playingLink.isNotBlank() && playingLink == storyKey
                    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor =
                            if (playingThis) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerLow)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            // One merged TalkBack stop for the whole headline block.
                            val req = itemFocus.getOrPut(i) { FocusRequester() }
                            Column(
                                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                    .focusRequester(req)
                                    .clickable(role = Role.Button) { onOpen(i, s) }
                                    .semantics(mergeDescendants = true) {
                                        contentDescription = LatestNewsLogic.itemDescription(
                                            s, i, stories.size, System.currentTimeMillis(),
                                            verboseSource, verboseTime, verbosePosition)
                                        stateDescription = when {
                                            busyThis -> tr("ملخصه الصوتي بيتجهز دلوقتي",
                                                "Its voice summary is being prepared")
                                            playingThis && playing ->
                                                tr("ملخصه الصوتي شغال دلوقتي",
                                                    "Its voice summary is playing")
                                            playingThis -> tr("ملخصه الصوتي واقف مؤقتًا",
                                                "Its voice summary is paused")
                                            else -> ""
                                        }
                                    },
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(s.title, style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.clearAndSetSemantics { })
                                Text("${s.source} • ${s.category} • " +
                                    LatestNewsLogic.relativeTime(s.publishedAt, System.currentTimeMillis()) +
                                    if (s.publishedAt > 0) " • ${fmtTime(s.publishedAt)}" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.clearAndSetSemantics { })
                                if (s.description.isNotBlank())
                                    Text(s.description.take(220), style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.clearAndSetSemantics { })
                            }
                            Button(onClick = { onListen(s) }, enabled = !busyThis,
                                modifier = Modifier.fillMaxWidth().height(56.dp)
                                    .semantics {
                                        contentDescription = when {
                                            busyThis -> tr("بنجهز الملخص الصوتي لخبر: ${s.title}",
                                                "Preparing the voice summary of: ${s.title}")
                                            playingThis && playing ->
                                                tr("إيقاف مؤقت لملخص خبر: ${s.title}",
                                                    "Pause the summary of: ${s.title}")
                                            playingThis -> tr("كمّل الاستماع لملخص خبر: ${s.title}",
                                                "Resume the summary of: ${s.title}")
                                            else -> tr("اسمع ملخص صوتي لخبر: ${s.title}",
                                                "Listen to a voice summary of: ${s.title}")
                                        }
                                    }) {
                                Icon(when {
                                    busyThis -> Icons.Filled.HourglassTop
                                    playingThis && playing -> Icons.Filled.Pause
                                    else -> Icons.Filled.PlayArrow
                                }, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text(when {
                                    busyThis -> tr("بنجهز الملخص الصوتي…",
                                        "Preparing the summary…")
                                    playingThis && playing -> tr("إيقاف مؤقت", "Pause")
                                    playingThis -> tr("كمّل الاستماع", "Resume")
                                    else -> tr("اسمع ملخص الخبر ده",
                                        "Listen to this story's summary")
                                })
                            }
                        }
                    }
                }
                item { Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArticleScreen(
    story: Story, text: String, loadingText: Boolean, fallbackNote: String,
    status: String, summaryBusy: Boolean, isPlayingThis: Boolean, playing: Boolean,
    onBack: () -> Unit, onListen: () -> Unit, onShare: () -> Unit
) {
    val ctx = LocalContext.current
    BackHandler { onBack() }
    Scaffold(topBar = {
        TopAppBar(title = { Text(tr("قراءة الخبر", "Read story"),
            Modifier.semantics { heading() }) },
            navigationIcon = {
                IconButton(onClick = onBack, Modifier.size(52.dp)
                    .semantics { contentDescription =
                        tr("رجوع لقائمة آخر الأخبار", "Back to Latest news") }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                }
            })
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(story.title, style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.focusHeadingOnAppear("article-${story.link}"))
                    Text("${story.source} • ${story.category} • " +
                        LatestNewsLogic.relativeTime(story.publishedAt, System.currentTimeMillis()) +
                        if (story.publishedAt > 0) " • ${fmtTime(story.publishedAt)}" else "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(status, style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    Button(onClick = onListen, enabled = !summaryBusy,
                        modifier = Modifier.fillMaxWidth().height(64.dp)
                            .semantics {
                                contentDescription = when {
                                    summaryBusy -> tr("بنجهز الملخص الصوتي للخبر ده",
                                        "Preparing this story's voice summary")
                                    isPlayingThis && playing ->
                                        tr("إيقاف مؤقت للملخص الصوتي", "Pause the voice summary")
                                    isPlayingThis -> tr("كمّل الاستماع للملخص الصوتي",
                                        "Resume the voice summary")
                                    else -> tr("اسمع ملخص صوتي للخبر ده",
                                        "Listen to a voice summary of this story")
                                }
                            },
                        shape = MaterialTheme.shapes.large) {
                        Icon(when {
                            summaryBusy -> Icons.Filled.HourglassTop
                            isPlayingThis && playing -> Icons.Filled.Pause
                            else -> Icons.Filled.RecordVoiceOver
                        }, contentDescription = null, Modifier.size(28.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(when {
                            summaryBusy -> tr("بنجهز الملخص الصوتي…",
                                "Preparing the summary…")
                            isPlayingThis && playing -> tr("إيقاف مؤقت", "Pause")
                            isPlayingThis -> tr("كمّل الاستماع", "Resume")
                            else -> tr("اسمع ملخص صوتي للخبر ده",
                                "Listen to this story's summary")
                        }, style = MaterialTheme.typography.titleLarge)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (story.link.isNotBlank()) OutlinedButton(onClick = {
                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(story.link)))
                        }, Modifier.weight(1f).heightIn(min = 56.dp)
                            .semantics { contentDescription = tr(
                                "افتح الخبر الأصلي في المتصفح",
                                "Open the original story in the browser") }) {
                            Icon(Icons.Filled.OpenInNew, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(tr("الخبر الأصلي", "Original story"))
                        }
                        OutlinedButton(onClick = onShare, Modifier.weight(1f).heightIn(min = 56.dp)
                            .semantics { contentDescription =
                                tr("شارك نص الخبر ده", "Share this story's text") }) {
                            Icon(Icons.Filled.Share, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(tr("شارك الخبر", "Share story"))
                        }
                    }
                }
            }
            if (loadingText) item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LinearProgressIndicator(Modifier.fillMaxWidth()
                        .semantics { contentDescription =
                            tr("جاري جلب نص الخبر الكامل", "Fetching the full story text") })
                    Text(tr("بنجيب نص الخبر الكامل من المصدر…",
                        "Fetching the full story text from the source…"),
                        style = MaterialTheme.typography.bodyLarge)
                }
            }
            if (fallbackNote.isNotBlank()) item {
                Text(fallbackNote, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val paras = LatestNewsLogic.paragraphs(text)
            if (paras.isEmpty() && !loadingText) item {
                Text(tr("مفيش نص متاح للخبر ده من المصدر. تقدر تفتح الخبر الأصلي في المتصفح من الزر اللي فوق، أو تسمع ملخصه الصوتي.",
                    "No text is available for this story from the source. Open the original in the browser above, or hear its voice summary."),
                    style = MaterialTheme.typography.bodyLarge)
            }
            itemsIndexed(paras) { _, p ->
                Text(p, style = MaterialTheme.typography.bodyLarge)
            }
            item { Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars)) }
        }
    }
}
