package com.sawtmasr.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class MainActivity : ComponentActivity() {
    private val pendingAction = mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingAction.value = actionOf(intent)
        val settings = Settings(this)
        Scheduler.schedule(this, settings)
        setContent {
            var themeMode by remember { mutableStateOf(settings.themeMode) }
            SawtMasrTheme(themeMode) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        App(initialAction = pendingAction.value, onThemeChange = { mode ->
                            settings.themeMode = mode; themeMode = mode
                        })
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingAction.value = actionOf(intent)
    }

    private fun actionOf(intent: Intent?): String = when (intent?.action) {
        "com.sawtmasr.action.GENERATE" -> "generate"
        "com.sawtmasr.action.SETTINGS" -> "settings"
        else -> intent?.getStringExtra("action") ?: ""
    }
}

private fun fmtTime(ms: Long): String {
    if (ms <= 0) return ""
    val f = SimpleDateFormat("d MMM, h:mm a", Locale.of("ar", "EG"))
    f.timeZone = TimeZone.getTimeZone("Africa/Cairo")
    return f.format(Date(ms))
}

private fun fmtDateLong(): String {
    val f = SimpleDateFormat("EEEE، d MMMM yyyy", Locale.of("ar", "EG"))
    f.timeZone = TimeZone.getTimeZone("Africa/Cairo")
    return f.format(Date())
}

private fun greeting(): String {
    val h = Calendar.getInstance(TimeZone.getTimeZone("Africa/Cairo")).get(Calendar.HOUR_OF_DAY)
    return when (h) {
        in 5..11 -> "صباح الخير ☀️"
        in 12..16 -> "نهارك سعيد 🌤️"
        in 17..21 -> "مساء الخير 🌙"
        else -> "أهلاً بيك 🌙"
    }
}

enum class ChunkAudioState { NotStarted, Generating, Ready, Failed }
enum class Screen { Home, Settings, History, Onboarding }

@Composable
fun App(initialAction: String = "", onThemeChange: (String) -> Unit = {}) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val settings = remember { Settings(ctx) }
    val scope = rememberCoroutineScope()
    var screen by remember {
        mutableStateOf(when {
            initialAction == "settings" -> Screen.Settings
            !settings.onboarded -> Screen.Onboarding
            else -> Screen.Home
        })
    }
    var status by remember { mutableStateOf("دوس «اعمل نشرة النهارده» عشان نجيب أحدث الأخبار.") }
    var busy by remember { mutableStateOf(false) }
    var stories by remember { mutableStateOf<List<Story>>(emptyList()) }
    var chunks by remember { mutableStateOf<List<Chunk>>(emptyList()) }
    var failures by remember { mutableStateOf<List<String>>(emptyList()) }
    var current by remember { mutableIntStateOf(-1) }
    var playing by remember { mutableStateOf(false) }
    var awaitingFirstAudio by remember { mutableStateOf(false) }
    var generationId by remember { mutableIntStateOf(0) }
    var playlistStart by remember { mutableIntStateOf(-1) }
    var playlistEnd by remember { mutableIntStateOf(-1) }
    var positionMs by remember { mutableLongStateOf(0) }
    var durationMs by remember { mutableLongStateOf(0) }
    var historyRefresh by remember { mutableIntStateOf(0) }
    val chunkStates = remember { mutableStateListOf<ChunkAudioState>() }
    val chunkErrors = remember { mutableStateListOf<String>() }
    val preloadJobs = remember { mutableMapOf<Int, Deferred<File>>() }
    var controller by remember { mutableStateOf<MediaController?>(null) }
    DisposableEffect(Unit) {
        val token = SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))
        val future = MediaController.Builder(ctx, token).buildAsync()
        future.addListener({ try { controller = future.get() } catch (e: Exception) {} },
            MoreExecutors.directExecutor())
        onDispose {
            PlaybackService.onChunkCommand = null
            try { MediaController.releaseFuture(future) } catch (e: Exception) {}
        }
    }
    var foreground by remember { mutableStateOf(true) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> foreground = true
                Lifecycle.Event.ON_STOP -> foreground = false
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    // Player progress polling for the progress bar.
    LaunchedEffect(controller, playing) {
        while (true) {
            controller?.let {
                positionMs = it.currentPosition.coerceAtLeast(0)
                durationMs = it.duration.coerceAtLeast(0)
            }
            delay(500)
        }
    }

    fun announce(msg: String) {
        status = msg
        @Suppress("DEPRECATION") view.announceForAccessibility(msg)
    }
    fun haptic() {
        try {
            val vib = if (Build.VERSION.SDK_INT >= 31)
                ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator
            else @Suppress("DEPRECATION") ctx.getSystemService(Vibrator::class.java)
            vib?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 120, 80, 180), -1))
        } catch (e: Exception) { }
    }
    fun notifyIfBackgrounded(text: String) {
        if (foreground) return
        try {
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            nm.createNotificationChannel(NotificationChannel(
                "briefing_ready", "النشرة جاهزة", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "تنبيه لما تجهيز نشرة صوت مصر يخلص"
            })
            val intent = PendingIntent.getActivity(ctx, 1,
                Intent(ctx, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val n = NotificationCompat.Builder(ctx, "briefing_ready")
                .setSmallIcon(R.drawable.ic_stat_mic)
                .setContentTitle("صوت مصر")
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setContentIntent(intent).setAutoCancel(true)
                .build()
            nm.notify(2003, n)
        } catch (e: Exception) { }
    }
    fun completionFeedback(msg: String) { announce(msg); haptic(); notifyIfBackgrounded(msg) }

    fun cacheFile(chunk: Chunk): File {
        val key = MessageDigest.getInstance("SHA-256")
            .digest("v2|${settings.ttsModel}|${settings.voice}|${settings.style}|${chunk.text}".toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(File(ctx.cacheDir, "audio").apply { mkdirs() }, "$key.wav")
    }
    fun resetChunkStates(list: List<Chunk>) {
        chunkStates.clear(); chunkErrors.clear()
        list.forEach {
            val f = cacheFile(it)
            chunkStates.add(if (f.exists() && f.length() > 0) ChunkAudioState.Ready else ChunkAudioState.NotStarted)
            chunkErrors.add("")
        }
    }
    fun refreshChunkStates() {
        chunks.forEachIndexed { i, c ->
            if (i in chunkStates.indices && chunkStates[i] != ChunkAudioState.Generating) {
                val f = cacheFile(c)
                chunkStates[i] = when {
                    f.exists() && f.length() > 0 -> ChunkAudioState.Ready
                    chunkStates[i] == ChunkAudioState.Failed -> ChunkAudioState.Failed
                    else -> ChunkAudioState.NotStarted
                }
            }
        }
    }
    fun onChunkReady(index: Int) {
        val c = controller
        if (c != null && playlistEnd == index - 1 && current in 0..index) {
            var i = index
            while (i < chunks.size && i in chunkStates.indices &&
                chunkStates[i] == ChunkAudioState.Ready && cacheFile(chunks[i]).exists()) {
                c.addMediaItem(chunkMediaItem(cacheFile(chunks[i]), chunks[i], i))
                playlistEnd = i; i++
            }
        }
        if (index == 0 && awaitingFirstAudio) {
            awaitingFirstAudio = false
            if (current < 0) completionFeedback("الصوت جاهز. دوس تشغيل واسمع النشرة.")
            else { haptic(); notifyIfBackgrounded("الصوت جاهز.") }
        }
    }
    fun ensureAudio(index: Int): Deferred<File> {
        preloadJobs[index]?.let { if (it.isActive) return it }
        val gen = generationId
        val chunk = chunks[index]
        val deferred = scope.async {
            val file = cacheFile(chunk)
            if (file.exists() && file.length() > 0) {
                if (gen == generationId && index in chunkStates.indices) {
                    chunkStates[index] = ChunkAudioState.Ready; onChunkReady(index)
                }
                return@async file
            }
            if (settings.apiKey.isBlank())
                throw IllegalStateException("محتاج مفتاح Gemini API عشان الصوت يشتغل. حطه في الإعدادات. النص جاهز تقدر تقراه.")
            if (gen == generationId && index in chunkStates.indices) {
                chunkStates[index] = ChunkAudioState.Generating; chunkErrors[index] = ""
            }
            try {
                val audio = withContext(Dispatchers.IO) {
                    Gemini.synthesize(settings.apiKey, settings.ttsModel, settings.voice, settings.style, chunk.text)
                }
                withContext(Dispatchers.IO) { file.writeBytes(audio) }
                if (gen == generationId && index in chunkStates.indices) {
                    chunkStates[index] = ChunkAudioState.Ready; onChunkReady(index)
                }
                file
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (gen == generationId && index in chunkStates.indices) {
                    chunkStates[index] = ChunkAudioState.Failed
                    chunkErrors[index] = e.message ?: "خطأ غير معروف"
                }
                throw e
            }
        }
        preloadJobs[index] = deferred
        deferred.invokeOnCompletion { if (preloadJobs[index] === deferred) preloadJobs.remove(index) }
        return deferred
    }
    fun preload(index: Int) {
        if (index !in chunks.indices || settings.apiKey.isBlank()) return
        scope.launch {
            try { ensureAudio(index).await() } catch (e: Exception) {
                if (index == 0 && awaitingFirstAudio) {
                    awaitingFirstAudio = false
                    val msg = "نص النشرة جاهز، بس تجهيز الصوت فشل: ${e.message} تقدر تعيد المحاولة من جزء المقدمة تحت."
                    announce(msg); notifyIfBackgrounded(msg)
                }
            }
        }
    }
    fun preloadWindow(center: Int) { preload(center + 1); preload(center + 2) }
    fun retryChunk(index: Int) {
        if (index in chunkStates.indices) {
            chunkStates[index] = ChunkAudioState.NotStarted; chunkErrors[index] = ""
        }
        preload(index)
    }
    fun playChunk(index: Int) {
        if (index !in chunks.indices) { playing = false; return }
        current = index
        preloadWindow(index)
        scope.launch {
            try {
                if (index in chunkStates.indices && chunkStates[index] != ChunkAudioState.Ready)
                    status = "بنجهز صوت: ${chunks[index].title}"
                ensureAudio(index).await()
                val c = controller
                if (c == null) {
                    status = "مشغّل الصوت لسه بيجهز، دوس تشغيل تاني."; playing = false
                } else {
                    val items = mutableListOf<androidx.media3.common.MediaItem>()
                    var end = index
                    while (end < chunks.size && cacheFile(chunks[end]).exists() &&
                        cacheFile(chunks[end]).length() > 0) {
                        items.add(chunkMediaItem(cacheFile(chunks[end]), chunks[end], end)); end++
                    }
                    playlistStart = index; playlistEnd = end - 1
                    c.setMediaItems(items, 0, 0)
                    c.setPlaybackSpeed(settings.speed)
                    c.prepare(); c.play()
                    playing = true; status = "بيتذاع دلوقتي: ${chunks[index].title}"
                    preloadWindow(index)
                }
            } catch (e: CancellationException) { }
            catch (e: Exception) { announce("مشكلة في الصوت: ${e.message}"); playing = false }
        }
    }
    fun nextChunk() {
        val c = controller
        if (c != null && c.hasNextMediaItem()) { c.seekToNextMediaItem(); c.play() }
        else playChunk(if (current < 0) 0 else current + 1)
    }
    fun prevChunk() {
        val c = controller
        if (c != null && c.hasPreviousMediaItem()) { c.seekToPreviousMediaItem(); c.play() }
        else if (current > 0) playChunk(current - 1)
    }

    fun generate() {
        if (busy) return
        busy = true; failures = emptyList()
        generationId++; awaitingFirstAudio = false
        preloadJobs.values.forEach { it.cancel() }; preloadJobs.clear()
        controller?.stop(); controller?.clearMediaItems()
        current = -1; playing = false; playlistStart = -1; playlistEnd = -1
        announce("بنجيب الأخبار من المصادر…")
        scope.launch {
            try {
                val (all, fails) = withContext(Dispatchers.IO) {
                    val acc = mutableListOf<Story>(); val fl = mutableListOf<String>()
                    val feeds = Sources.presets.filter { settings.sourceOn(it) }.toMutableList()
                    if (settings.customRss.isNotBlank())
                        feeds.add(FeedSource("custom", "مصدر مخصص", "مخصص", settings.customRss.trim(), true))
                    if (feeds.isEmpty()) fl.add("مفيش مصادر مفعّلة. فعّل مصدر من الإعدادات.")
                    for (src in feeds) {
                        try {
                            val parsed = FeedParser.parse(Net.getText(src.url), src.name, src.category)
                            acc += parsed
                            val newest = parsed.maxOfOrNull { it.publishedAt } ?: 0
                            settings.setSourceHealth(src.id, "ok|${System.currentTimeMillis()}|$newest|${parsed.size}")
                        } catch (e: Exception) {
                            fl.add("${src.name}: ${e.message}")
                            settings.setSourceHealth(src.id, "fail|${System.currentTimeMillis()}|0|${e.message}")
                        }
                    }
                    acc to fl
                }
                failures = fails
                val cutoff = System.currentTimeMillis() - 36L * 3600 * 1000
                val fresh = all.filter { it.publishedAt == 0L || it.publishedAt >= cutoff }
                    .sortedWith(compareByDescending<Story> { it.publishedAt })
                var selected = Dedupe.dedupe(fresh)
                selected = KeywordFilter.apply(selected,
                    KeywordFilter.parse(settings.followKeywords),
                    KeywordFilter.parse(settings.blockKeywords), settings.governorate)
                selected = selected.take(settings.storyCount)
                // Enrich thin descriptions from the article page (top stories).
                if (settings.extractArticles && settings.apiKey.isNotBlank() && selected.isNotEmpty()) {
                    announce("بنقرأ تفاصيل أهم الأخبار…")
                    selected = withContext(Dispatchers.IO) {
                        selected.mapIndexed { i, s -> if (i < 6) ArticleExtractor.enrich(s) else s }
                    }
                }
                stories = selected
                if (selected.isEmpty()) {
                    chunks = emptyList(); resetChunkStates(emptyList())
                    val msg = "ملقيناش أخبار. اتأكد من النت والمصادر المفعّلة وكلمات الحظر في الإعدادات."
                    announce(msg); notifyIfBackgrounded(msg)
                } else if (settings.apiKey.isBlank()) {
                    chunks = Gemini.localScript(selected); resetChunkStates(chunks)
                    withContext(Dispatchers.IO) { HistoryStore.save(ctx, chunks, selected, settings.retentionDays) }
                    historyRefresh++
                    completionFeedback("جبنا ${selected.size} خبر من غير تكرار. حط مفتاح Gemini في الإعدادات عشان الملخص والصوت يشتغلوا — النص الأساسي جاهز تحت.")
                } else {
                    announce("بنلخص ${selected.size} خبر بـ ${settings.summarizerModel}…")
                    val inputText = selected.joinToString("\n") { it.title + it.description }
                    chunks = withContext(Dispatchers.IO) {
                        Gemini.summarize(settings.apiKey, settings.summarizerModel, selected, settings.dialect, settings.tone)
                    }
                    resetChunkStates(chunks)
                    // Usage accounting (rough estimate).
                    val outText = chunks.joinToString("\n") { it.text }
                    val audioSec = (outText.length / 13.0).toInt() // ~13 chars/sec Arabic speech
                    settings.usageBriefings += 1
                    settings.usageInputTokens += UsageEstimate.tokensApprox(inputText)
                    settings.usageOutputTokens += UsageEstimate.tokensApprox(outText)
                    settings.usageAudioSeconds += audioSec
                    settings.lastUsageNote = UsageEstimate.note(settings.summarizerModel, inputText, outText, audioSec)
                    withContext(Dispatchers.IO) { HistoryStore.save(ctx, chunks, selected, settings.retentionDays) }
                    historyRefresh++
                    announce("النشرة جاهزة: ${selected.size} خبر. بنجهز الصوت…")
                    awaitingFirstAudio = true
                    preload(0); preload(1)
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                val msg = "حصلت مشكلة: ${e.message}"
                announce(msg); notifyIfBackgrounded(msg)
                if (stories.isNotEmpty()) {
                    chunks = Gemini.localScript(stories); resetChunkStates(chunks)
                    awaitingFirstAudio = settings.apiKey.isNotBlank()
                    preload(0); preload(1)
                }
            } finally { busy = false }
        }
    }

    fun loadHistoryEntry(entry: HistoryEntry) {
        generationId++; awaitingFirstAudio = false
        preloadJobs.values.forEach { it.cancel() }; preloadJobs.clear()
        controller?.stop(); controller?.clearMediaItems()
        current = -1; playing = false; playlistStart = -1; playlistEnd = -1
        stories = entry.stories; chunks = entry.chunks; failures = emptyList()
        resetChunkStates(chunks)
        screen = Screen.Home
        announce("فتحنا نشرة ${fmtTime(entry.createdAt)} — ${entry.storyCount} خبر.")
        if (settings.apiKey.isNotBlank()) { preload(0); preload(1) }
    }

    fun shareTranscript() {
        val text = chunks.joinToString("\n\n") { "${it.title}\n${it.text}" }
        val share = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "نشرة صوت مصر")
            putExtra(Intent.EXTRA_TEXT, text)
        }
        ctx.startActivity(Intent.createChooser(share, "شارك نص النشرة"))
    }

    fun shareAudio() {
        scope.launch {
            try {
                val ready = chunks.indices.filter { cacheFile(chunks[it]).exists() }
                if (ready.isEmpty()) { announce("الصوت لسه مش جاهز للمشاركة. شغّل النشرة الأول عشان الأجزاء تتجهز."); return@launch }
                val file = withContext(Dispatchers.IO) {
                    val dir = File(ctx.cacheDir, "shared").apply { mkdirs() }
                    val out = File(dir, "sawtmasr-briefing.wav")
                    // Concatenate WAV chunks (same PCM format): keep first header, append data.
                    val parts = ready.map { cacheFile(chunks[it]).readBytes() }
                    val dataSize = parts.sumOf { (it.size - 44).coerceAtLeast(0) }
                    out.outputStream().use { os ->
                        val header = parts.first().copyOf(44)
                        fun put32(off: Int, v: Int) {
                            header[off] = (v and 0xff).toByte(); header[off + 1] = (v shr 8 and 0xff).toByte()
                            header[off + 2] = (v shr 16 and 0xff).toByte(); header[off + 3] = (v shr 24 and 0xff).toByte()
                        }
                        put32(4, 36 + dataSize); put32(40, dataSize)
                        os.write(header)
                        parts.forEach { if (it.size > 44) os.write(it, 44, it.size - 44) }
                    }
                    out
                }
                val uri = FileProvider.getUriForFile(ctx, "com.sawtmasr.app.fileprovider", file)
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "audio/wav"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "نشرة صوت مصر")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                ctx.startActivity(Intent.createChooser(share, "شارك صوت النشرة"))
            } catch (e: Exception) { announce("مشكلة في مشاركة الصوت: ${e.message}") }
        }
    }

    DisposableEffect(controller) {
        val c = controller ?: return@DisposableEffect onDispose {}
        val listener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                val idx = mediaItem?.mediaId?.toIntOrNull() ?: return
                if (idx != current && idx in chunks.indices) {
                    current = idx
                    status = "بيتذاع دلوقتي: ${chunks[idx].title}"
                    preloadWindow(idx)
                }
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED && current >= 0) {
                    if (current + 1 < chunks.size) playChunk(current + 1)
                    else { playing = false; announce("خلصت النشرة. يومك سعيد.") }
                }
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onPlayerError(error: PlaybackException) {
                announce("مشكلة في التشغيل: ${error.message}"); playing = false
            }
        }
        c.addListener(listener)
        onDispose { c.removeListener(listener) }
    }
    SideEffect { PlaybackService.onChunkCommand = { next -> if (next) nextChunk() else prevChunk() } }
    LaunchedEffect(initialAction) {
        if (initialAction == "generate" && settings.onboarded) { screen = Screen.Home; generate() }
        if (initialAction == "settings") screen = Screen.Settings
    }

    when (screen) {
        Screen.Onboarding -> OnboardingScreen(settings,
            onDone = { settings.onboarded = true; screen = Screen.Home },
            announce = { announce(it) })
        Screen.Settings -> SettingsScreen(settings, onThemeChange,
            onBack = {
                screen = Screen.Home; refreshChunkStates()
                if (chunks.isNotEmpty() && settings.apiKey.isNotBlank()) {
                    if (current < 0) { preload(0); preload(1) } else preloadWindow(current)
                }
            },
            onOpenOnboarding = { screen = Screen.Onboarding },
            onPreviewVoice = { voice -> previewVoice(ctx, settings, controller, voice, scope, ::announce) })
        Screen.History -> HistoryScreen(settings, historyRefresh,
            onBack = { screen = Screen.Home },
            onOpen = { loadHistoryEntry(it) },
            onChanged = { historyRefresh++ })
        Screen.Home -> HomeScreen(
            settings = settings, status = status, busy = busy, stories = stories, chunks = chunks,
            failures = failures, current = current, playing = playing,
            chunkStates = chunkStates, chunkErrors = chunkErrors,
            positionMs = positionMs, durationMs = durationMs,
            onGenerate = { generate() },
            onPlayPause = {
                val c = controller
                when {
                    playing -> { c?.pause(); playing = false }
                    c != null && c.playbackState == Player.STATE_ENDED -> playChunk(0)
                    current in chunks.indices && c != null && c.mediaItemCount > 0 -> { c.play(); playing = true }
                    else -> playChunk(if (current in chunks.indices) current else 0)
                }
            },
            onNext = { nextChunk() }, onPrev = { prevChunk() },
            onPlayChunk = { playChunk(it) }, onRetryChunk = { retryChunk(it) },
            onOpenSettings = { screen = Screen.Settings },
            onOpenHistory = { screen = Screen.History },
            onShareText = { shareTranscript() }, onShareAudio = { shareAudio() },
            onSeek = { frac ->
                controller?.let { if (it.duration > 0) it.seekTo((it.duration * frac).toLong()) }
            }
        )
    }
}

/** One-tap Arabic voice preview, cached per voice+model. */
fun previewVoice(ctx: Context, settings: Settings, controller: MediaController?,
                 voice: String, scope: kotlinx.coroutines.CoroutineScope, announce: (String) -> Unit) {
    if (settings.apiKey.isBlank()) { announce("حط مفتاح Gemini الأول عشان تسمع معاينة الصوت."); return }
    val sample = "أهلاً بيك في صوت مصر. دي معاينة لصوت $voice، ودي نشرة أخبار مصر اليومية."
    val key = MessageDigest.getInstance("SHA-256")
        .digest("preview|${settings.ttsModel}|$voice|${settings.style}".toByteArray())
        .joinToString("") { "%02x".format(it) }
    val file = File(File(ctx.cacheDir, "audio").apply { mkdirs() }, "$key.wav")
    scope.launch {
        try {
            announce("بنجهز معاينة صوت $voice…")
            if (!file.exists() || file.length() == 0L) {
                val audio = withContext(Dispatchers.IO) {
                    Gemini.synthesize(settings.apiKey, settings.ttsModel, voice, settings.style, sample)
                }
                withContext(Dispatchers.IO) { file.writeBytes(audio) }
            }
            val c = controller
            if (c == null) { announce("المشغّل لسه بيجهز، حاول تاني."); return@launch }
            c.setMediaItem(chunkMediaItem(file, Chunk("معاينة صوت $voice", "صوت مصر", sample, ""), -1))
            c.prepare(); c.play()
            announce("بيتذاع دلوقتي: معاينة صوت $voice")
        } catch (e: Exception) { announce("مشكلة في معاينة الصوت: ${e.message}") }
    }
}

// ================= Home =================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    settings: Settings, status: String, busy: Boolean, stories: List<Story>, chunks: List<Chunk>,
    failures: List<String>, current: Int, playing: Boolean,
    chunkStates: List<ChunkAudioState>, chunkErrors: List<String>,
    positionMs: Long, durationMs: Long,
    onGenerate: () -> Unit, onPlayPause: () -> Unit, onNext: () -> Unit, onPrev: () -> Unit,
    onPlayChunk: (Int) -> Unit, onRetryChunk: (Int) -> Unit,
    onOpenSettings: () -> Unit, onOpenHistory: () -> Unit,
    onShareText: () -> Unit, onShareAudio: () -> Unit, onSeek: (Float) -> Unit
) {
    val ctx = LocalContext.current
    var profileRefresh by remember { mutableIntStateOf(0) }
    @Suppress("UNUSED_EXPRESSION") profileRefresh
    val readyCount = chunkStates.count { it == ChunkAudioState.Ready }
    val generatingAudio = chunkStates.any { it == ChunkAudioState.Generating }
    val estMinutes = if (chunks.isEmpty()) 0
        else maxOf(1, (chunks.sumOf { it.text.length } / 780.0).toInt())

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item { Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars)) }
        // ---- Hero ----
        item {
            Card(
                Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = Color.Transparent)
            ) {
                Box(Modifier.background(Brush.linearGradient(
                    listOf(Brand.TealDeep, Brand.Teal, Brand.TealBright)))) {
                    Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(52.dp).clip(CircleShape).background(Brand.Amber),
                                contentAlignment = Alignment.Center) {
                                Icon(Icons.Filled.Mic, contentDescription = null,
                                    tint = Brand.TealDeep, modifier = Modifier.size(30.dp))
                            }
                            Spacer(Modifier.width(14.dp))
                            Column {
                                Text("صوت مصر", color = Color.White,
                                    style = MaterialTheme.typography.headlineLarge)
                                Text("Sawt Masr — نشرة مصر بصوتك المفضل",
                                    color = Color.White.copy(alpha = 0.85f),
                                    style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        Text("${greeting()}  •  ${fmtDateLong()}",
                            color = Brand.Amber, style = MaterialTheme.typography.titleMedium)
                        Text(
                            when {
                                chunks.isNotEmpty() -> "نشرة جاهزة: ${stories.size} خبر • حوالي $estMinutes دقيقة • صوت ${settings.voice}"
                                else -> "أخبار مصر من مصراوي واليوم السابع وغيرهم، ملخصة ومتذاعة بصوت Gemini."
                            },
                            color = Color.White.copy(alpha = 0.92f),
                            style = MaterialTheme.typography.bodyLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            IconButton(onClick = onOpenHistory,
                                modifier = Modifier.size(52.dp)
                                    .semantics { contentDescription = "افتح سجل النشرات السابقة" }) {
                                Icon(Icons.Filled.History, contentDescription = null, tint = Color.White)
                            }
                            IconButton(onClick = onOpenSettings,
                                modifier = Modifier.size(52.dp)
                                    .semantics { contentDescription = "افتح الإعدادات: المفتاح، الصوت، المصادر، الميعاد، المظهر" }) {
                                Icon(Icons.Filled.Settings, contentDescription = null, tint = Color.White)
                            }
                        }
                    }
                }
            }
        }
        // ---- Profiles ----
        item {
            Text("الملف الشخصي (Profile)", style = MaterialTheme.typography.titleMedium)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 6.dp)) {
                items(Profiles.all(settings)) { p ->
                    FilterChip(
                        selected = settings.activeProfile == p.id,
                        onClick = { Profiles.apply(settings, p); profileRefresh++ },
                        label = { Text(p.name) },
                        modifier = Modifier.heightIn(min = 48.dp)
                            .semantics { contentDescription = "فعّل ملف ${p.name}" })
                }
            }
        }
        // ---- Generate + status ----
        item {
            Button(onClick = onGenerate, enabled = !busy,
                modifier = Modifier.fillMaxWidth().height(68.dp)
                    .semantics { contentDescription = "اعمل نشرة النهارده" },
                shape = MaterialTheme.shapes.large) {
                Icon(Icons.Filled.Mic, contentDescription = null, Modifier.size(28.dp))
                Spacer(Modifier.width(10.dp))
                Text(if (busy) "بنجهز النشرة…" else "اعمل نشرة النهارده",
                    style = MaterialTheme.typography.titleLarge)
            }
            AnimatedVisibility(busy, enter = fadeIn(), exit = fadeOut()) {
                Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LinearProgressIndicator(Modifier.fillMaxWidth()
                        .semantics { contentDescription = "جاري تجهيز النشرة" })
                    repeat(3) {
                        Box(Modifier.fillMaxWidth().height(18.dp)
                            .clip(MaterialTheme.shapes.small)
                            .background(MaterialTheme.colorScheme.surfaceVariant))
                    }
                }
            }
            Text(status, Modifier.padding(top = 10.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyLarge)
            failures.forEach {
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.WarningAmber, contentDescription = null,
                        tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(it, color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (chunks.isNotEmpty() && settings.apiKey.isNotBlank()) {
                Text("الصوت الجاهز: $readyCount من ${chunks.size} جزء" +
                    if (generatingAudio) " — ولسه بنجهز الباقي في الخلفية" else "",
                    Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(
                    progress = { if (chunks.isEmpty()) 0f else readyCount.toFloat() / chunks.size },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                        .semantics { contentDescription = "تقدم تجهيز الصوت: $readyCount من ${chunks.size}" })
            }
            if (settings.apiKey.isBlank() && chunks.isEmpty()) {
                Card(Modifier.fillMaxWidth().padding(top = 10.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Key, contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("محتاج مفتاح Gemini عشان الصوت يشتغل",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer)
                            Text("المفتاح مجاني من Google AI Studio وبيتحفظ مشفّر على جهازك بس.",
                                color = MaterialTheme.colorScheme.onSecondaryContainer)
                        }
                        Button(onClick = onOpenSettings, Modifier.heightIn(min = 52.dp)) {
                            Text("حط المفتاح")
                        }
                    }
                }
            }
        }
        // ---- Player ----
        if (chunks.isNotEmpty()) item {
            Card(Modifier.fillMaxWidth().animateContentSize(),
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (current in chunks.indices) chunks[current].title else "نشرة صوت مصر",
                        style = MaterialTheme.typography.titleLarge)
                    Text(
                        if (current in chunks.indices)
                            "الجزء ${current + 1} من ${chunks.size} • ${chunks[current].source} • سرعة ${settings.speed}x"
                        else "${chunks.size} جزء • حوالي $estMinutes دقيقة • سرعة ${settings.speed}x",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (durationMs > 0) {
                        var scrub by remember(positionMs) {
                            mutableFloatStateOf(positionMs.toFloat() / durationMs)
                        }
                        Slider(value = scrub, onValueChange = { scrub = it },
                            onValueChangeFinished = { onSeek(scrub) },
                            modifier = Modifier.fillMaxWidth()
                                .semantics { contentDescription = "شريط تقدم الجزء الحالي" })
                    }
                    Row(Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalIconButton(onClick = onPrev, modifier = Modifier.size(60.dp)
                            .semantics { contentDescription = "الخبر اللي قبله" }) {
                            Icon(Icons.Filled.SkipPrevious, contentDescription = null, Modifier.size(32.dp))
                        }
                        FilledIconButton(onClick = onPlayPause, modifier = Modifier.size(80.dp)
                            .semantics { contentDescription = if (playing) "إيقاف مؤقت" else "تشغيل النشرة" }) {
                            Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = null, Modifier.size(44.dp))
                        }
                        FilledTonalIconButton(onClick = onNext, modifier = Modifier.size(60.dp)
                            .semantics { contentDescription = "الخبر اللي بعده" }) {
                            Icon(Icons.Filled.SkipNext, contentDescription = null, Modifier.size(32.dp))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onShareText, Modifier.weight(1f).height(52.dp)
                            .semantics { contentDescription = "شارك نص النشرة" }) {
                            Icon(Icons.Filled.Share, contentDescription = null)
                            Spacer(Modifier.width(6.dp)); Text("شارك النص")
                        }
                        OutlinedButton(onClick = onShareAudio, Modifier.weight(1f).height(52.dp)
                            .semantics { contentDescription = "شارك صوت النشرة كملف" }) {
                            Icon(Icons.Filled.AudioFile, contentDescription = null)
                            Spacer(Modifier.width(6.dp)); Text("شارك الصوت")
                        }
                    }
                    if (settings.lastUsageNote.isNotBlank())
                        Text(settings.lastUsageNote, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        // ---- Chapters / transcript ----
        if (chunks.isNotEmpty()) {
            item { SectionTitle(Icons.Filled.Article, "أجزاء النشرة ونصها") }
            itemsIndexed(chunks) { i, c ->
                val state = chunkStates.getOrElse(i) { ChunkAudioState.NotStarted }
                val stateText = when (state) {
                    ChunkAudioState.Ready -> "الصوت جاهز"
                    ChunkAudioState.Generating -> "الصوت بيتجهز…"
                    ChunkAudioState.Failed -> "تجهيز الصوت فشل: ${chunkErrors.getOrElse(i) { "" }}"
                    ChunkAudioState.NotStarted -> "الصوت لسه متجهزش"
                }
                val isCurrent = i == current
                Card(Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor =
                        if (isCurrent) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(40.dp).clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center) {
                                if (isCurrent && playing)
                                    Icon(Icons.Filled.GraphicEq, contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimary)
                                else Text("${i + 1}", color = MaterialTheme.colorScheme.onPrimary,
                                    fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(c.title, style = MaterialTheme.typography.titleMedium)
                                if (c.source.isNotBlank())
                                    Text(c.source, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(
                                when (state) {
                                    ChunkAudioState.Ready -> Icons.Filled.CheckCircle
                                    ChunkAudioState.Generating -> Icons.Filled.HourglassTop
                                    ChunkAudioState.Failed -> Icons.Filled.Error
                                    ChunkAudioState.NotStarted -> Icons.Filled.RadioButtonUnchecked
                                },
                                contentDescription = "حالة صوت الجزء ${i + 1}: $stateText",
                                tint = when (state) {
                                    ChunkAudioState.Ready -> MaterialTheme.colorScheme.primary
                                    ChunkAudioState.Failed -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                })
                        }
                        Text(stateText, style = MaterialTheme.typography.bodySmall,
                            color = if (state == ChunkAudioState.Failed)
                                MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(c.text, style = MaterialTheme.typography.bodyLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = { onPlayChunk(i) }, Modifier.heightIn(min = 52.dp)) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                Text("اسمع الجزء ده")
                            }
                            if (state == ChunkAudioState.Failed)
                                TextButton(onClick = { onRetryChunk(i) }, Modifier.heightIn(min = 52.dp)
                                    .semantics { contentDescription = "أعد تجهيز صوت الجزء ${i + 1}" }) {
                                    Icon(Icons.Filled.Replay, contentDescription = null)
                                    Text("أعد المحاولة")
                                }
                            if (c.link.isNotBlank()) TextButton(onClick = {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(c.link)))
                            }, Modifier.heightIn(min = 52.dp)) {
                                Icon(Icons.Filled.OpenInNew, contentDescription = null)
                                Text("الخبر الأصلي")
                            }
                        }
                    }
                }
            }
        }
        // ---- Selected stories ----
        if (stories.isNotEmpty()) {
            item { SectionTitle(Icons.Filled.Newspaper, "الأخبار المختارة (${stories.size})") }
            itemsIndexed(stories) { _, s ->
                Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(s.title, style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            AssistChip(onClick = {}, label = { Text(s.source) },
                                modifier = Modifier.heightIn(min = 40.dp))
                            AssistChip(onClick = {}, label = { Text(s.category) },
                                modifier = Modifier.heightIn(min = 40.dp))
                            if (s.publishedAt > 0) AssistChip(onClick = {},
                                label = { Text(fmtTime(s.publishedAt)) },
                                modifier = Modifier.heightIn(min = 40.dp))
                        }
                        if (s.description.isNotBlank())
                            Text(s.description.take(320), style = MaterialTheme.typography.bodyMedium)
                        if (s.link.isNotBlank()) TextButton(onClick = {
                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(s.link)))
                        }, Modifier.heightIn(min = 52.dp)) {
                            Icon(Icons.Filled.OpenInNew, contentDescription = null)
                            Text("افتح الخبر الأصلي")
                        }
                    }
                }
            }
        }
        if (chunks.isEmpty() && !busy) item {
            Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.Radio, contentDescription = null, Modifier.size(56.dp),
                        tint = MaterialTheme.colorScheme.primary)
                    Text("نشرة النهارده لسه متعملتش", style = MaterialTheme.typography.titleLarge)
                    Text("دوس الزر اللي فوق، وهنقرأ لك أهم أخبار مصر بصوت إذاعي في دقايق.",
                        style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        item { Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars)) }
    }
}

@Composable
fun SectionTitle(icon: ImageVector, title: String) {
    Row(verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(top = 6.dp)
            .semantics { contentDescription = title }) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Text(title, style = MaterialTheme.typography.titleLarge)
    }
}

// ================= Onboarding =================

@Composable
fun OnboardingScreen(settings: Settings, onDone: () -> Unit, announce: (String) -> Unit) {
    val ctx = LocalContext.current
    var step by remember { mutableIntStateOf(0) }
    var refresh by remember { mutableIntStateOf(0) }
    @Suppress("UNUSED_EXPRESSION") refresh
    BackHandler(enabled = step > 0) { step-- }
    Scaffold { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item { Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars)) }
            item {
                LinearProgressIndicator(progress = { (step + 1) / 4f },
                    modifier = Modifier.fillMaxWidth()
                        .semantics { contentDescription = "خطوة ${step + 1} من 4 في الإعداد" })
            }
            when (step) {
                0 -> item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(96.dp).clip(CircleShape)
                            .background(Brush.linearGradient(listOf(Brand.Teal, Brand.TealBright))),
                            contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.Mic, contentDescription = null,
                                tint = Brand.Amber, modifier = Modifier.size(54.dp))
                        }
                        Text("أهلاً بيك في صوت مصر 🎙", style = MaterialTheme.typography.headlineLarge)
                        Text("كل يوم، أهم أخبار مصر من مصادر مصرية موثوقة، ملخصة ومتذاعة بصوت إذاعي من اختيارك — بالعامية المصرية أو الفصحى.",
                            style = MaterialTheme.typography.bodyLarge)
                        Text("الإعداد بياخد دقيقة واحدة: مفتاح مجاني من Google، واختيار الصوت والميعاد. وكل حاجة تقدر تغيّرها بعدين من الإعدادات.",
                            style = MaterialTheme.typography.bodyLarge)
                    }
                }
                1 -> item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SectionTitle(Icons.Filled.Key, "مفتاح Gemini المجاني")
                        Text("الصوت والتلخيص بيشتغلوا بمفتاحك الشخصي من Google AI Studio — مجاني، وبيتحفظ مشفّر على جهازك بس، ومبيتبعتش لأي حد غير Google.",
                            style = MaterialTheme.typography.bodyLarge)
                        Text("١) دوس الزر اللي تحت وافتح AI Studio\n٢) سجّل دخول بحساب Google ودوس «Get API key»\n٣) اعمل مفتاح جديد وانسخه\n٤) ارجع هنا والصقه",
                            style = MaterialTheme.typography.bodyLarge)
                        OutlinedButton(onClick = {
                            ctx.startActivity(Intent(Intent.ACTION_VIEW,
                                Uri.parse("https://aistudio.google.com/apikey")))
                        }, Modifier.fillMaxWidth().height(56.dp)
                            .semantics { contentDescription = "افتح Google AI Studio عشان تعمل مفتاح مجاني" }) {
                            Icon(Icons.Filled.OpenInNew, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("افتح Google AI Studio")
                        }
                        val keyState = rememberTextFieldState(settings.apiKey)
                        OutlinedSecureTextField(keyState,
                            label = { Text("الصق مفتاح Gemini هنا") },
                            modifier = Modifier.fillMaxWidth())
                        Button(onClick = {
                            settings.apiKey = keyState.text.toString(); refresh++
                            announce(if (keyState.text.isNotBlank()) "اتحفظ المفتاح. كمّل الإعداد."
                                     else "لسه مفيش مفتاح. تقدر تكمل وتضيفه بعدين من الإعدادات.")
                        }, Modifier.fillMaxWidth().height(56.dp)) { Text("احفظ المفتاح") }
                        if (settings.apiKey.isNotBlank())
                            Text("✓ المفتاح محفوظ", color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.titleMedium)
                    }
                }
                2 -> item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SectionTitle(Icons.Filled.Tune, "اختار نشرتك")
                        ChoiceRow("اللهجة", listOf("egyptian" to "عامية مصرية", "msa" to "فصحى"),
                            settings.dialect) { settings.dialect = it; refresh++ }
                        ChoiceRow("عدد الأخبار", listOf("5" to "5", "10" to "10", "15" to "15"),
                            settings.storyCount.toString()) { settings.storyCount = it.toInt(); refresh++ }
                        Text("الصوت: ${settings.voice} (تقدر تسمع معاينة وتغيّره من الإعدادات)",
                            style = MaterialTheme.typography.bodyLarge)
                        Text("المصادر الأساسية مفعّلة: مصراوي واليوم السابع. تقدر تزود مصادر تانية من الإعدادات.",
                            style = MaterialTheme.typography.bodyLarge)
                    }
                }
                else -> item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SectionTitle(Icons.Filled.Notifications, "ميعاد النشرة اليومية")
                        ChoiceRow("الساعة",
                            (5..12).map { it.toString() to "$it صباحًا" } +
                                listOf("18" to "6 مساءً", "21" to "9 مساءً"),
                            settings.notifyHour.toString()) {
                            settings.notifyHour = it.toInt(); Scheduler.schedule(ctx, settings); refresh++
                        }
                        Text("هنبعتلك تنبيه كل يوم حوالين الميعاد ده، فيه أزرار: اسمع، بعد ساعة، تخطي النهارده.",
                            style = MaterialTheme.typography.bodyLarge)
                        Text("على شاومي وسامسونج، لو التنبيهات اتأخرت اسمح للتطبيق بالنشاط في الخلفية من إعدادات البطارية.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (step > 0) OutlinedButton(onClick = { step-- },
                        Modifier.weight(1f).height(60.dp)) { Text("رجوع") }
                    Button(onClick = { if (step < 3) step++ else onDone() },
                        Modifier.weight(2f).height(60.dp)
                            .semantics { contentDescription =
                                if (step < 3) "الخطوة اللي بعدها" else "خلص الإعداد وابدأ" }) {
                        Text(if (step < 3) "اللي بعده" else "يلا نبدأ 🎧",
                            style = MaterialTheme.typography.titleLarge)
                    }
                }
                TextButton(onClick = onDone, Modifier.fillMaxWidth().heightIn(min = 52.dp)
                    .semantics { contentDescription = "تخطي الإعداد دلوقتي" }) {
                    Text("تخطي دلوقتي — هظبط كل حاجة من الإعدادات")
                }
                Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
            }
        }
    }
}

// ================= History =================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(settings: Settings, refreshKey: Int, onBack: () -> Unit,
                  onOpen: (HistoryEntry) -> Unit, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    var localRefresh by remember { mutableIntStateOf(0) }
    val entries = remember(refreshKey, localRefresh) { HistoryStore.load(ctx) }
    BackHandler { onBack() }
    Scaffold(topBar = {
        TopAppBar(title = { Text("سجل النشرات") }, navigationIcon = {
            IconButton(onClick = onBack, Modifier.size(52.dp)
                .semantics { contentDescription = "رجوع لشاشة النشرة" }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
            }
        }, actions = {
            if (entries.isNotEmpty()) IconButton(onClick = {
                HistoryStore.clear(ctx); localRefresh++; onChanged()
            }, Modifier.size(52.dp).semantics { contentDescription = "امسح كل السجل" }) {
                Icon(Icons.Filled.DeleteSweep, contentDescription = null)
            }
        })
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (entries.isEmpty()) item {
                Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Column(Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.History, contentDescription = null, Modifier.size(52.dp),
                            tint = MaterialTheme.colorScheme.primary)
                        Text("مفيش نشرات محفوظة لسه", style = MaterialTheme.typography.titleLarge)
                        Text("أول نشرة تعملها هتتحفظ هنا عشان تسمعها تاني في أي وقت. الاحتفاظ الحالي: ${settings.retentionDays} يوم (من الإعدادات).",
                            style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            items(entries) { e ->
                Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(fmtTime(e.createdAt), style = MaterialTheme.typography.titleMedium)
                        Text("${e.storyCount} خبر • ${e.chunks.size} جزء صوتي",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        e.stories.take(3).forEach {
                            Text("• ${it.title}", style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { onOpen(e) }, Modifier.height(52.dp)
                                .semantics { contentDescription = "افتح واسمع نشرة ${fmtTime(e.createdAt)}" }) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(6.dp)); Text("اسمعها")
                            }
                            OutlinedButton(onClick = {
                                HistoryStore.delete(ctx, e.id); localRefresh++; onChanged()
                            }, Modifier.height(52.dp)
                                .semantics { contentDescription = "امسح نشرة ${fmtTime(e.createdAt)}" }) {
                                Icon(Icons.Filled.Delete, contentDescription = null)
                                Spacer(Modifier.width(6.dp)); Text("امسح")
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars)) }
        }
    }
}

// ================= Settings =================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(settings: Settings, onThemeChange: (String) -> Unit, onBack: () -> Unit,
                   onOpenOnboarding: () -> Unit, onPreviewVoice: (String) -> Unit) {
    val ctx = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    fun bump() { refresh++ }
    @Suppress("UNUSED_EXPRESSION") refresh
    BackHandler { onBack() }
    Scaffold(topBar = {
        TopAppBar(title = { Text("الإعدادات") }, navigationIcon = {
            IconButton(onClick = onBack, Modifier.size(52.dp)
                .semantics { contentDescription = "رجوع لشاشة النشرة" }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
            }
        })
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {

            item {
                SettingsSection(Icons.Filled.Person, "الملفات الشخصية (Profiles)") {
                    Profiles.all(settings).forEach { p ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .clickable { Profiles.apply(settings, p); bump() },
                            verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = settings.activeProfile == p.id,
                                onClick = { Profiles.apply(settings, p); bump() },
                                modifier = Modifier.semantics {
                                    contentDescription = "فعّل ملف ${p.name}" })
                            Column(Modifier.weight(1f)) {
                                Text(p.name, style = MaterialTheme.typography.titleMedium)
                                Text("${p.storyCount} خبر • ${if (p.dialect == "egyptian") "عامية" else "فصحى"} • ${p.sources.size} مصدر",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (p.custom) IconButton(onClick = {
                                Profiles.deleteCustom(settings, p.id); bump()
                            }, Modifier.size(52.dp)
                                .semantics { contentDescription = "امسح ملف ${p.name}" }) {
                                Icon(Icons.Filled.Delete, contentDescription = null)
                            }
                        }
                    }
                    var newName by remember { mutableStateOf("") }
                    OutlinedTextField(newName, { newName = it },
                        label = { Text("اسم ملف جديد من إعداداتي الحالية") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Button(onClick = {
                        if (newName.isNotBlank()) { Profiles.saveCustom(settings, newName.trim()); newName = ""; bump() }
                    }, enabled = newName.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().height(52.dp)) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Spacer(Modifier.width(6.dp)); Text("احفظ الإعدادات الحالية كملف")
                    }
                }
            }
            item {
                SettingsSection(Icons.Filled.Palette, "المظهر") {
                    ChoiceRow("المظهر (Dark mode)", listOf(
                        "system" to "حسب النظام", "light" to "فاتح", "dark" to "غامق"),
                        settings.themeMode) { settings.themeMode = it; onThemeChange(it); bump() }
                    Text("على أندرويد 12 أو أحدث، الألوان بتتاخد من ألوان جهازك (Material You)، وهوية صوت مصر الخضراء والدهبية باينة في الشاشة الرئيسية.",
                        style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(onClick = onOpenOnboarding,
                        Modifier.fillMaxWidth().height(52.dp)
                            .semantics { contentDescription = "شغّل معالج الإعداد من الأول" }) {
                        Icon(Icons.Filled.Replay, contentDescription = null)
                        Spacer(Modifier.width(6.dp)); Text("شغّل معالج الإعداد تاني")
                    }
                }
            }
            item {
                SettingsSection(Icons.Filled.Key, "مفتاح Gemini API") {
                    val keyState = rememberTextFieldState(settings.apiKey)
                    OutlinedSecureTextField(keyState,
                        label = { Text("مفتاح Gemini API (Google AI Studio)") },
                        modifier = Modifier.fillMaxWidth())
                    Text(if (settings.secureAvailable)
                        "المفتاح بيتحفظ مشفّر على الجهاز (Android Keystore) ومبيتبعتش غير لـ Google."
                    else "⚠ التخزين المشفّر مش متاح على الجهاز ده، المفتاح مش هيتحفظ.")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { settings.apiKey = keyState.text.toString(); bump() },
                            Modifier.weight(1f).height(52.dp)) { Text("احفظ المفتاح") }
                        OutlinedButton(onClick = {
                            ctx.startActivity(Intent(Intent.ACTION_VIEW,
                                Uri.parse("https://aistudio.google.com/apikey")))
                        }, Modifier.weight(1f).height(52.dp)
                            .semantics { contentDescription = "افتح Google AI Studio عشان تعمل مفتاح مجاني" }) {
                            Text("اعمل مفتاح مجاني")
                        }
                    }
                }
            }
            item {
                SettingsSection(Icons.Filled.RecordVoiceOver, "الصوت والنماذج") {
                    ChoiceRow("نموذج التلخيص", listOf(
                        "gemini-3.1-flash-lite" to "الأرخص Flash-Lite",
                        "gemini-3.8-flash" to "أحدث Flash"), settings.summarizerModel) {
                        settings.summarizerModel = it; bump()
                    }
                    var sumCustom by remember { mutableStateOf("") }
                    OutlinedTextField(sumCustom, { sumCustom = it },
                        label = { Text("أو اسم نموذج تلخيص يدوي") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                    if (sumCustom.isNotBlank())
                        Button(onClick = { settings.summarizerModel = sumCustom.trim(); bump() },
                            Modifier.fillMaxWidth().height(52.dp)) { Text("استخدم النموذج ده: $sumCustom") }
                    ChoiceRow("نموذج الصوت TTS", listOf(
                        "gemini-3.8-flash-lite-tts" to "Flash-Lite TTS (أرخص)",
                        "gemini-3.8-flash-tts" to "Flash TTS (أجود)"), settings.ttsModel) {
                        settings.ttsModel = it; bump()
                    }
                    var ttsCustom by remember { mutableStateOf("") }
                    OutlinedTextField(ttsCustom, { ttsCustom = it },
                        label = { Text("أو اسم نموذج صوت يدوي") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                    if (ttsCustom.isNotBlank())
                        Button(onClick = { settings.ttsModel = ttsCustom.trim(); bump() },
                            Modifier.fillMaxWidth().height(52.dp)) { Text("استخدم نموذج الصوت ده") }
                    Text("الصوت (Voice): ${settings.voice}", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onPreviewVoice(settings.voice) },
                            Modifier.weight(1f).height(56.dp)
                                .semantics { contentDescription = "اسمع معاينة صوت ${settings.voice}" }) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(6.dp)); Text("اسمع معاينة")
                        }
                    }
                    var voiceOpen by remember { mutableStateOf(false) }
                    OutlinedButton(onClick = { voiceOpen = true },
                        Modifier.fillMaxWidth().height(56.dp)
                            .semantics { contentDescription = "اختر صوت القارئ من ${Sources.voices.size} صوت" }) {
                        Text("اختر صوت من ${Sources.voices.size} صوت")
                    }
                    if (voiceOpen) {
                        AlertDialog(onDismissRequest = { voiceOpen = false }, title = { Text("اختر الصوت") },
                            text = {
                                LazyColumn(Modifier.height(460.dp)) {
                                    itemsIndexed(Sources.voices) { _, v ->
                                        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp),
                                            verticalAlignment = Alignment.CenterVertically) {
                                            TextButton(onClick = {
                                                settings.voice = v; voiceOpen = false; bump()
                                            }, Modifier.weight(1f).heightIn(min = 56.dp)) {
                                                Text(if (v == settings.voice) "✓ $v" else v)
                                            }
                                            IconButton(onClick = { onPreviewVoice(v) },
                                                Modifier.size(52.dp)
                                                    .semantics { contentDescription = "اسمع معاينة صوت $v" }) {
                                                Icon(Icons.Filled.PlayCircle, contentDescription = null)
                                            }
                                        }
                                    }
                                }
                            }, confirmButton = {
                                TextButton(onClick = { voiceOpen = false }) { Text("إغلاق") }
                            })
                    }
                    var style by remember { mutableStateOf(settings.style) }
                    OutlinedTextField(style, { style = it },
                        label = { Text("أسلوب القراءة (Style) — توجيه للصوت ومبيتقراش بصوت عالي") },
                        modifier = Modifier.fillMaxWidth())
                    Button(onClick = { settings.style = style; bump() },
                        Modifier.fillMaxWidth().height(52.dp)) { Text("احفظ الأسلوب") }
                    ChoiceRow("سرعة التشغيل", listOf(
                        "0.75" to "0.75x", "1.0" to "1x", "1.25" to "1.25x", "1.5" to "1.5x"),
                        settings.speed.toString()) { settings.speed = it.toFloat(); bump() }
                }
            }
            item {
                SettingsSection(Icons.Filled.Newspaper, "النشرة") {
                    ChoiceRow("اللهجة", listOf("egyptian" to "عامية مصرية", "msa" to "فصحى"),
                        settings.dialect) { settings.dialect = it; bump() }
                    ChoiceRow("عدد الأخبار", listOf("5" to "5", "10" to "10", "15" to "15", "20" to "20"),
                        settings.storyCount.toString()) { settings.storyCount = it.toInt(); bump() }
                    var tone by remember { mutableStateOf(settings.tone) }
                    OutlinedTextField(tone, { tone = it },
                        label = { Text("نبرة النشرة (Tone)") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Button(onClick = { settings.tone = tone; bump() },
                        Modifier.fillMaxWidth().height(52.dp)) { Text("احفظ النبرة") }
                    SwitchRow("اقرأ تفاصيل الخبر من صفحته (تلخيص أغنى)", settings.extractArticles) {
                        settings.extractArticles = it; bump()
                    }
                    var follow by remember { mutableStateOf(settings.followKeywords) }
                    OutlinedTextField(follow, { follow = it },
                        label = { Text("كلمات أتابعها (افصل بفاصلة) — بتطلع فوق") },
                        modifier = Modifier.fillMaxWidth())
                    var block by remember { mutableStateOf(settings.blockKeywords) }
                    OutlinedTextField(block, { block = it },
                        label = { Text("كلمات أحظرها (افصل بفاصلة) — بتتشال") },
                        modifier = Modifier.fillMaxWidth())
                    var gov by remember { mutableStateOf(settings.governorate) }
                    OutlinedTextField(gov, { gov = it },
                        label = { Text("محافظتي (اختياري) — أخبارها بتطلع فوق") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Button(onClick = {
                        settings.followKeywords = follow; settings.blockKeywords = block
                        settings.governorate = gov.trim(); bump()
                    }, Modifier.fillMaxWidth().height(52.dp)) { Text("احفظ الكلمات والمحافظة") }
                    ChoiceRow("الاحتفاظ بسجل النشرات", listOf(
                        "7" to "أسبوع", "14" to "أسبوعين", "30" to "شهر", "90" to "3 شهور"),
                        settings.retentionDays.toString()) { settings.retentionDays = it.toInt(); bump() }
                }
            }
            item {
                SettingsSection(Icons.Filled.RssFeed, "المصادر") {
                    Sources.presets.forEach { src ->
                        Column {
                            SwitchRow(src.name, settings.sourceOn(src)) {
                                settings.setSourceOn(src, it); bump()
                            }
                            val health = settings.sourceHealth(src.id)
                            if (health.isNotBlank()) {
                                val parts = health.split("|")
                                val ok = parts.getOrNull(0) == "ok"
                                val whenMs = parts.getOrNull(1)?.toLongOrNull() ?: 0
                                val newest = parts.getOrNull(2)?.toLongOrNull() ?: 0
                                Text(
                                    if (ok) "✓ شغال — آخر فحص ${fmtTime(whenMs)}" +
                                        if (newest > 0) "، أحدث خبر ${fmtTime(newest)}" else ""
                                    else "⚠ آخر محاولة فشلت ${fmtTime(whenMs)}: ${parts.getOrNull(3) ?: ""}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (ok) MaterialTheme.colorScheme.onSurfaceVariant
                                            else MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(start = 8.dp, bottom = 4.dp)
                                        .semantics { contentDescription = "حالة مصدر ${src.name}" })
                            }
                        }
                    }
                    var custom by remember { mutableStateOf(settings.customRss) }
                    OutlinedTextField(custom, { custom = it },
                        label = { Text("رابط RSS مخصص (اختياري)") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Button(onClick = { settings.customRss = custom; bump() },
                        Modifier.fillMaxWidth().height(52.dp)) { Text("احفظ المصدر المخصص") }
                    Text("مصادر زي الأهرام والوطن والقاهرة 24 ملهاش RSS عام شغال دلوقتي (اتفحصت)، فمش موجودة هنا — لو عندك رابط RSS لأي مصدر حطه فوق وهيشتغل.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                SettingsSection(Icons.Filled.Notifications, "التنبيه اليومي") {
                    SwitchRow("تنبيه يومي بالنشرة", settings.dailyEnabled) {
                        settings.dailyEnabled = it; Scheduler.schedule(ctx, settings); bump()
                    }
                    ChoiceRow("الساعة",
                        (5..12).map { it.toString() to "$it صباحًا" } +
                            listOf("18" to "6 مساءً", "21" to "9 مساءً"),
                        settings.notifyHour.toString()) {
                        settings.notifyHour = it.toInt(); Scheduler.schedule(ctx, settings); bump()
                    }
                    ChoiceRow("الدقيقة", listOf("0" to ":00", "15" to ":15", "30" to ":30", "45" to ":45"),
                        settings.notifyMinute.toString()) {
                        settings.notifyMinute = it.toInt(); Scheduler.schedule(ctx, settings); bump()
                    }
                    Text("التنبيه فيه أزرار: اسمع، بعد ساعة، تخطي النهارده. وبييجي حوالين الميعاد (أندرويد مبيضمنش الدقيقة بالظبط). لو اتأخر على شاومي/سامسونج، اسمح للتطبيق بالنشاط في الخلفية من إعدادات البطارية.",
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
            item {
                SettingsSection(Icons.Filled.Payments, "الاستخدام والتكلفة التقديرية") {
                    Text("نشرات اتعملت: ${settings.usageBriefings}")
                    Text("توكنز تلخيص (تقديري): دخل ${settings.usageInputTokens} • خرج ${settings.usageOutputTokens}")
                    Text("صوت اتولّد (تقديري): حوالي ${settings.usageAudioSeconds / 60} دقيقة")
                    if (settings.lastUsageNote.isNotBlank()) Text(settings.lastUsageNote)
                    Text("دي تقديرات تقريبية عشان تبقى عارف استهلاكك؛ الفوترة الفعلية على حسابك في Google AI Studio، والنماذج الافتراضية هي الأرخص.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                Text("صوت مصر Sawt Masr — الإصدار 1.0.0\nأخبار مصر اليومية بصوت Gemini، بمفتاحك الشخصي. المفتاح مبيخرجش من جهازك غير لـ Google.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
            }
        }
    }
}

@Composable
fun SettingsSection(icon: ImageVector, title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.semantics { contentDescription = "قسم $title" }) {
                Box(Modifier.size(42.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Spacer(Modifier.width(12.dp))
                Text(title, style = MaterialTheme.typography.titleLarge)
            }
            content()
        }
    }
}

@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, Modifier.weight(1f).padding(end = 8.dp),
            style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onChange,
            modifier = Modifier.semantics { contentDescription = label })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChoiceRow(label: String, options: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()) {
            options.forEach { (value, text) ->
                FilterChip(selected = value == selected, onClick = { onPick(value) },
                    label = { Text(text) },
                    modifier = Modifier.heightIn(min = 48.dp)
                        .semantics { contentDescription = "$label: $text" })
            }
        }
    }
}
