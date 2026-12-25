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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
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

/**
 * Sawt Al-Akhbar (صوت الأخبار) v2.0.1 — general news voice app.
 * Native Kotlin/Compose, Material 3, Media3 session playback.
 * Design: deep teal + warm amber identity evolved from Sawt Masr,
 * dynamic color with branded fallback, bottom navigation (rail on wide
 * screens), mini-player, expressive rounded shapes, calm Simple mode.
 */

class MainActivity : ComponentActivity() {
    private val pendingAction = mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingAction.value = actionOf(intent)
        val settings = Settings(this)
        settings.migrateCatalog202()
        Scheduler.schedule(this, settings)
        UpdateScheduler.schedule(this, settings)
        setContent {
            var uiRefresh by remember { mutableIntStateOf(0) }
            @Suppress("UNUSED_EXPRESSION") uiRefresh
            val lang = UiLang.resolve(settings.uiLanguage)
            AppLocale.lang = lang
            UiLang.current = lang
            AppLocale.region = Regions.byId(settings.regionId)
            SawtMasrTheme(
                themeMode = settings.themeMode,
                dynamicColor = settings.dynamicColor,
                accent = settings.accent,
                highContrast = settings.highContrast,
                boldText = settings.boldText
            ) {
                val density = LocalDensity.current
                CompositionLocalProvider(
                    LocalLayoutDirection provides
                        if (UiLang.isRtl(lang)) LayoutDirection.Rtl else LayoutDirection.Ltr,
                    LocalUiLang provides lang,
                    LocalDensity provides Density(
                        density.density, density.fontScale * settings.fontScale)
                ) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        App(initialAction = pendingAction.value,
                            onThemeChange = { uiRefresh++ },
                            onUiChanged = { uiRefresh++ })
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
        "com.sawtmasr.action.LATEST" -> "latest"
        "com.sawtmasr.action.UPDATES" -> "updates"
        else -> intent?.getStringExtra("action") ?: ""
    }
}

/** Current UI language + region for date/time formatting (per-locale). */
object AppLocale {
    @Volatile var lang: String = "ar"
    @Volatile var region: Region = Regions.byId("eg")
    val locale: Locale get() = if (lang == "en") Locale.ENGLISH
        else Locale.forLanguageTag(region.hl)
    val timeZone: TimeZone get() = TimeZone.getTimeZone(region.timeZone)
}

fun fmtTime(ms: Long): String {
    if (ms <= 0) return ""
    val f = SimpleDateFormat("d MMM, h:mm a", AppLocale.locale)
    f.timeZone = AppLocale.timeZone
    return f.format(Date(ms))
}

private fun fmtDateLong(): String {
    val f = SimpleDateFormat(if (AppLocale.lang == "en") "EEEE, d MMMM yyyy"
        else "EEEE، d MMMM yyyy", AppLocale.locale)
    f.timeZone = AppLocale.timeZone
    return f.format(Date())
}

private fun greeting(lang: String): String {
    val h = Calendar.getInstance(AppLocale.timeZone).get(Calendar.HOUR_OF_DAY)
    return when (h) {
        in 5..11 -> tr(lang, "صباح الخير ☀️", "Good morning ☀️")
        in 12..16 -> tr(lang, "نهارك سعيد 🌤️", "Good afternoon 🌤️")
        in 17..21 -> tr(lang, "مساء الخير 🌙", "Good evening 🌙")
        else -> tr(lang, "أهلاً بيك 🌙", "Hello 🌙")
    }
}

enum class ChunkAudioState { NotStarted, Generating, Ready, Failed }
enum class Screen { Home, Settings, History, Onboarding, Latest, Article }

@Composable
fun App(initialAction: String = "", onThemeChange: (String) -> Unit = {},
        onUiChanged: () -> Unit = {}) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val settings = remember { Settings(ctx) }
    val lang = UiLang.resolve(settings.uiLanguage)
    fun L(ar: String, en: String) = tr(lang, ar, en)
    val scope = rememberCoroutineScope()
    var screen by remember {
        mutableStateOf(when {
            initialAction == "settings" -> Screen.Settings
            initialAction == "updates" -> Screen.Settings
            initialAction == "latest" -> Screen.Latest
            !settings.onboarded -> Screen.Onboarding
            else -> Screen.Home
        })
    }
    var status by remember { mutableStateOf(
        L("دوس «اعمل نشرة النهارده» عشان نجيب أحدث الأخبار.",
          "Tap \u201CMake today's briefing\u201D to fetch the latest news.")) }
    var busy by remember { mutableStateOf(false) }
    var stories by remember { mutableStateOf<List<Story>>(emptyList()) }
    var editorReasons by remember { mutableStateOf<List<String>>(emptyList()) }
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
    var availableUpdate by remember { mutableStateOf<UpdateInfo?>(null) }
    var settingsInitialPage by remember {
        mutableStateOf(if (initialAction == "updates") "updates" else "menu")
    }
    var latestStories by remember { mutableStateOf<List<Story>>(emptyList()) }
    var latestLoading by remember { mutableStateOf(false) }
    var latestError by remember { mutableStateOf("") }
    var latestFailures by remember { mutableStateOf<List<String>>(emptyList()) }
    var latestStatus by remember { mutableStateOf(
        L("دوس «حدّث الأخبار» عشان نجيب أحدث الأخبار، الأحدث الأول.",
          "Tap Refresh to fetch the latest news, newest first.")) }
    var latestLoadedAt by remember { mutableLongStateOf(0) }
    var latestReturnIndex by remember { mutableIntStateOf(-1) }
    val latestListState = rememberLazyListState()
    var articleStory by remember { mutableStateOf<Story?>(null) }
    var articleText by remember { mutableStateOf("") }
    var articleLoading by remember { mutableStateOf(false) }
    var articleNote by remember { mutableStateOf("") }
    var articleStatus by remember { mutableStateOf("") }
    var articleGen by remember { mutableIntStateOf(0) }
    var summaryBusyLink by remember { mutableStateOf("") }
    var singleLink by remember { mutableStateOf("") }
    var singleTitle by remember { mutableStateOf("") }
    val summaryCache = remember { mutableMapOf<String, String>() }
    fun storyKey(st: Story) = st.link.ifBlank { st.title }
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
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx,
                Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    // Self-update (v1.1.0): one check per 12 hours while the app is open, so a
    // new release is offered without waiting for the daily background check.
    LaunchedEffect(Unit) {
        if (!settings.autoUpdate) return@LaunchedEffect
        if (System.currentTimeMillis() - settings.lastUpdateCheck < 12L * 3600 * 1000)
            return@LaunchedEffect
        val info = withContext(Dispatchers.IO) { Updater.checkForUpdate(ctx) }
        settings.lastUpdateCheck = System.currentTimeMillis()
        availableUpdate = info
    }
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
    fun announceOnly(msg: String) {
        @Suppress("DEPRECATION") view.announceForAccessibility(msg)
    }
    SideEffect { ProviderEvents.announce = { announceOnly(it) } }
    fun haptic() {
        if (!settings.hapticsEnabled) return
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
                "briefing_ready", L("النشرة جاهزة", "Briefing ready"),
                NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = L("تنبيه لما تجهيز نشرة صوت الأخبار يخلص",
                    "Alerts when your Sawt Al-Akhbar briefing is ready")
            })
            val intent = PendingIntent.getActivity(ctx, 1,
                Intent(ctx, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val n = NotificationCompat.Builder(ctx, "briefing_ready")
                .setSmallIcon(R.drawable.ic_stat_mic)
                .setContentTitle(L("صوت الأخبار", "Sawt Al-Akhbar"))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setContentIntent(intent).setAutoCancel(true)
                .build()
            nm.notify(2003, n)
        } catch (e: Exception) { }
    }
    /** Completion signal honoring the user's style: spoken / short / visual+haptic. */
    fun completionFeedback(msg: String) {
        when (settings.completionStyle) {
            "visual" -> { status = msg }
            "short" -> announce(msg.substringBefore(".").ifBlank { msg })
            else -> announce(msg)
        }
        haptic(); notifyIfBackgrounded(msg)
    }
    fun logError(msg: String) { ErrorLog.log(ctx, msg) }

    fun cacheFile(chunk: Chunk): File {
        val key = MessageDigest.getInstance("SHA-256")
            .digest("v3|${TtsProviders.fingerprint(settings)}|${chunk.text}".toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(File(ctx.cacheDir, "audio").apply { mkdirs() },
            "$key.${TtsProviders.extension(settings)}")
    }
    fun pruneAudioCache() {
        scope.launch(Dispatchers.IO) {
            try {
                val dir = File(ctx.cacheDir, "audio")
                val files = dir.listFiles()?.sortedBy { it.lastModified() } ?: return@launch
                val cutoff = System.currentTimeMillis() -
                    settings.cacheRetentionDays.coerceAtLeast(1) * 24L * 3600 * 1000
                files.filter { it.lastModified() < cutoff }.forEach { it.delete() }
                if (settings.cacheMaxMb > 0) {
                    var total = dir.listFiles()?.sumOf { it.length() } ?: 0
                    val limit = settings.cacheMaxMb * 1024L * 1024
                    for (f in dir.listFiles()?.sortedBy { it.lastModified() } ?: emptyList()) {
                        if (total <= limit) break
                        total -= f.length(); f.delete()
                    }
                }
            } catch (e: Exception) { }
        }
    }
    fun resetChunkStates(list: List<Chunk>) {
        chunkStates.clear(); chunkErrors.clear()
        list.forEach {
            val f = cacheFile(it)
            chunkStates.add(if (f.exists() && f.length() > 0)
                ChunkAudioState.Ready else ChunkAudioState.NotStarted)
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
            if (current < 0) completionFeedback(
                L("الصوت جاهز. دوس تشغيل واسمع النشرة.", "Audio is ready. Press play."))
            else { haptic(); notifyIfBackgrounded(L("الصوت جاهز.", "Audio is ready.")) }
        }
    }

    /**
     * Synthesize one chunk through the TTS provider chain: primary first,
     * then configured fallbacks (announced). Android TTS writes the cache
     * file directly; HTTP providers return bytes in their format.
     */
    suspend fun synthesizeToCache(chunkIn: Chunk, file: File) {
        // Final guard: no HTML/entities ever reach any TTS provider,
        // even from a dirty cached/history chunk.
        val chunk = chunkIn.copy(
            title = FeedParser.cleanText(chunkIn.title),
            text = FeedParser.cleanText(chunkIn.text))
        val chain = TtsProviders.chainConfigs(settings)
        var lastError: Exception? = null
        for ((i, cfg) in chain.withIndex()) {
            try {
                if (cfg.presetId == "android") {
                    AndroidTts.synthesizeToFile(ctx, chunk.text, file,
                        settings.dialect, Regions.byId(settings.regionId),
                        cfg.voice, settings.speed)
                } else {
                    val audio = withContext(Dispatchers.IO) {
                        TtsProviders.synthesizeConfig(settings, cfg, chunk.text)
                    }
                    withContext(Dispatchers.IO) { file.writeBytes(audio) }
                }
                if (i > 0) announceOnly(L(
                    "خدمة الصوت الأساسية فشلت، فاستخدمنا البديل ${cfg.displayName} ونجح.",
                    "The main voice service failed, so we used the fallback ${cfg.displayName} and it worked."))
                return
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                lastError = e
                logError("TTS ${cfg.displayName}: ${e.message}")
                if (i < chain.size - 1) announceOnly(L(
                    "فشل صوت ${cfg.displayName}: ${e.message} بنجرّب البديل اللي بعده…",
                    "Voice ${cfg.displayName} failed: ${e.message} Trying the next fallback…"))
            }
        }
        throw lastError ?: IllegalStateException(
            L("مفيش خدمة صوت مهيأة.", "No voice service is set up."))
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
            if (!TtsProviders.ready(settings))
                throw IllegalStateException(
                    TtsProviders.config(settings).missingAr("tts") + L(
                        " عشان الصوت يشتغل. النص جاهز تقدر تقراه.",
                        " so voice can work. The text is ready to read."))
            if (gen == generationId && index in chunkStates.indices) {
                chunkStates[index] = ChunkAudioState.Generating; chunkErrors[index] = ""
            }
            try {
                synthesizeToCache(chunk, file)
                if (gen == generationId && index in chunkStates.indices) {
                    chunkStates[index] = ChunkAudioState.Ready; onChunkReady(index)
                }
                file
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (gen == generationId && index in chunkStates.indices) {
                    chunkStates[index] = ChunkAudioState.Failed
                    chunkErrors[index] = e.message ?: L("خطأ غير معروف", "Unknown error")
                }
                throw e
            }
        }
        preloadJobs[index] = deferred
        deferred.invokeOnCompletion {
            if (preloadJobs[index] === deferred) preloadJobs.remove(index)
        }
        return deferred
    }
    fun preload(index: Int) {
        if (index !in chunks.indices || !TtsProviders.ready(settings)) return
        scope.launch {
            try { ensureAudio(index).await() } catch (e: Exception) {
                if (index == 0 && awaitingFirstAudio) {
                    awaitingFirstAudio = false
                    val msg = L("نص النشرة جاهز، بس تجهيز الصوت فشل: ${e.message} " +
                        "تقدر تعيد المحاولة من جزء المقدمة تحت، أو تفعّل بديل صوت من الإعدادات.",
                        "The briefing text is ready, but voice preparation failed: ${e.message} " +
                        "Retry from the intro part below, or enable a fallback voice in Settings.")
                    announce(msg); notifyIfBackgrounded(msg)
                }
            }
        }
    }
    fun preloadWindow(center: Int) {
        for (i in 1..settings.preloadCount) preload(center + i)
    }
    fun retryChunk(index: Int) {
        if (index in chunkStates.indices) {
            chunkStates[index] = ChunkAudioState.NotStarted; chunkErrors[index] = ""
        }
        preload(index)
    }
    fun playChunk(index: Int) {
        if (index !in chunks.indices) { playing = false; return }
        singleLink = ""; singleTitle = ""
        current = index
        preloadWindow(index)
        scope.launch {
            try {
                if (index in chunkStates.indices && chunkStates[index] != ChunkAudioState.Ready)
                    status = L("بنجهز صوت: ${chunks[index].title}",
                        "Preparing voice: ${chunks[index].title}")
                ensureAudio(index).await()
                val c = controller
                if (c == null) {
                    status = L("مشغّل الصوت لسه بيجهز، دوس تشغيل تاني.",
                        "The player is still starting; tap Play again."); playing = false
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
                    playing = true; status = L("بيتذاع دلوقتي: ${chunks[index].title}",
                        "Now playing: ${chunks[index].title}")
                    preloadWindow(index)
                }
            } catch (e: CancellationException) { }
            catch (e: Exception) {
                logError("Play chunk: ${e.message}")
                announce(L("مشكلة في الصوت: ${e.message}",
                    "Voice problem: ${e.message}")); playing = false
            }
        }
    }
    fun nextChunk() {
        if (singleLink.isNotBlank()) {
            announceOnly(L("ده ملخص خبر واحد، مفيش خبر بعده في التشغيل. ارجع لقائمة آخر الأخبار واختار خبر تاني.",
                "This is a single-story summary; there is no next story. Go back to Latest news and pick another."))
            return
        }
        val c = controller
        if (c != null && c.hasNextMediaItem()) { c.seekToNextMediaItem(); c.play() }
        else playChunk(if (current < 0) 0 else current + 1)
    }
    fun prevChunk() {
        if (singleLink.isNotBlank()) {
            announceOnly(L("ده ملخص خبر واحد، مفيش خبر قبله في التشغيل. ارجع لقائمة آخر الأخبار واختار خبر تاني.",
                "This is a single-story summary; there is no previous story. Go back to Latest news and pick another."))
            return
        }
        val c = controller
        if (c != null && c.hasPreviousMediaItem()) { c.seekToPreviousMediaItem(); c.play() }
        else if (current > 0) playChunk(current - 1)
    }

    suspend fun fetchFeeds(): Pair<List<Story>, List<String>> =
        withContext(Dispatchers.IO) {
            val acc = mutableListOf<Story>(); val fl = mutableListOf<String>()
            val feeds = NewsFeeds.enabledFeeds(settings)
            if (feeds.isEmpty())
                fl.add(L("مفيش مصادر مفعّلة. فعّل مصدر أو أخبار جوجل من الإعدادات، قسم الأخبار.",
                    "No sources are enabled. Enable a source or Google News in Settings, News section."))
            for (src in feeds) {
                try {
                    val parsed = FeedParser.parse(Net.getText(src.url), src.displayName, src.displayCategory)
                    acc += parsed
                    val newest = parsed.maxOfOrNull { it.publishedAt } ?: 0
                    settings.setSourceHealth(src.id,
                        "ok|${System.currentTimeMillis()}|$newest|${parsed.size}")
                } catch (e: Exception) {
                    fl.add("${src.displayName}: ${e.message}")
                    settings.setSourceHealth(src.id,
                        "fail|${System.currentTimeMillis()}|0|${e.message}")
                    logError("Feed ${src.name}: ${e.message}")
                }
            }
            acc to fl
        }

    fun generate() {
        if (busy) return
        busy = true; failures = emptyList()
        singleLink = ""; singleTitle = ""
        generationId++; awaitingFirstAudio = false
        preloadJobs.values.forEach { it.cancel() }; preloadJobs.clear()
        controller?.stop(); controller?.clearMediaItems()
        current = -1; playing = false; playlistStart = -1; playlistEnd = -1
        pruneAudioCache()
        announce(L("بنجيب الأخبار من المصادر…", "Fetching the news…"))
        scope.launch {
            try {
                val (all, fails) = fetchFeeds()
                failures = fails
                val cutoff = System.currentTimeMillis() - 36L * 3600 * 1000
                val fresh = all.filter { it.publishedAt == 0L || it.publishedAt >= cutoff }
                val ordered = when (settings.ordering) {
                    "priority" -> fresh.sortedWith(
                        compareByDescending<Story> { s ->
                            NewsFeeds.enabledFeeds(settings)
                                .firstOrNull { it.displayName == s.source }
                                ?.let { settings.sourceWeight(it.id) } ?: 0
                        }.thenByDescending { it.publishedAt })
                    "category" -> fresh.sortedWith(
                        compareBy<Story> { it.category }
                            .thenByDescending { it.publishedAt })
                    else -> fresh.sortedWith(compareByDescending<Story> { it.publishedAt })
                }
                // Editorial selection (v2.0.2): big pool -> cluster ->
                // AI editor (headlines only) -> summarize the selected.
                // Heuristic ranking is the fallback, never first-N junk.
                val blocked = KeywordFilter.parse(settings.blockKeywords)
                val follow = KeywordFilter.parse(settings.followKeywords)
                val unblocked = KeywordFilter.apply(ordered, emptyList(),
                    blocked, "")
                val candidates = if (settings.dedupeEnabled)
                    EditorialLogic.cluster(unblocked,
                        settings.dedupeSensitivity.toDouble())
                else unblocked.distinctBy { it.link.ifBlank { it.title } }
                    .map { Candidate(it.cleaned(), 1, listOf(it.source)) }
                val weights = NewsFeeds.enabledFeeds(settings)
                    .associate { it.displayName to settings.sourceWeight(it.id) }
                val want = settings.storyCount.coerceAtLeast(1)
                val pool = EditorialLogic.heuristicRank(candidates,
                    EditorialLogic.poolSize(want, settings.poolMultiplier),
                    follow, settings.governorate, weights,
                    System.currentTimeMillis(), settings.editorStrictness,
                    settings.junkFilterEnabled)
                var selected: List<Story>
                var reasons: List<String> = emptyList()
                var editorPromptText = ""
                if (pool.size <= want || !Summarizers.ready(settings)) {
                    selected = EditorialLogic.heuristicRank(pool, want, follow,
                        settings.governorate, weights, System.currentTimeMillis(),
                        settings.editorStrictness, settings.junkFilterEnabled)
                        .map { it.story }
                } else {
                    announce(L("بنختار أهم الأخبار ليك من ${pool.size} خبر…",
                        "Choosing the stories that matter most to you from ${pool.size} candidates…"))
                    try {
                        val (picks, promptText) = withContext(Dispatchers.IO) {
                            Summarizers.editSelect(settings, pool, want)
                        }
                        editorPromptText = promptText
                        val picked = picks.map { pool[it.candidateIndex] }
                        reasons = picks.map { it.reason }
                        logError("Editor: chose ${picked.size} of ${pool.size} — " +
                            picks.joinToString("; ") {
                                "#${it.candidateIndex + 1} ${pool[it.candidateIndex].story.title.take(60)}" +
                                if (it.reason.isNotBlank()) " (${it.reason})" else "" })
                        selected = if (picked.size >= want) picked.map { it.story }
                        else {
                            val rest = EditorialLogic.heuristicRank(
                                pool.filter { c -> picked.none { it.story.link == c.story.link &&
                                    it.story.title == c.story.title } },
                                want - picked.size, follow, settings.governorate,
                                weights, System.currentTimeMillis(),
                                settings.editorStrictness, settings.junkFilterEnabled)
                            reasons = reasons + rest.map { "" }
                            (picked + rest).map { it.story }
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) {
                        logError("Editor fallback: ${e.message}")
                        announceOnly(L(
                            "المحرر الذكي معرفش يختار، فاخترنا الأهم تلقائيًا حسب الأحدث والمصادر واهتماماتك.",
                            "The AI editor could not choose, so we picked the most important automatically by recency, sources and your interests."))
                        selected = EditorialLogic.heuristicRank(pool, want, follow,
                            settings.governorate, weights, System.currentTimeMillis(),
                            settings.editorStrictness, settings.junkFilterEnabled)
                            .map { it.story }
                    }
                }
                editorReasons = reasons
                if (settings.extractArticles && Summarizers.ready(settings) &&
                    selected.isNotEmpty()) {
                    announce(L("بنقرأ تفاصيل أهم الأخبار…", "Reading the top stories in detail…"))
                    selected = withContext(Dispatchers.IO) {
                        selected.mapIndexed { i, s ->
                            if (i < 6) ArticleExtractor.enrich(s) else s
                        }
                    }
                }
                stories = selected
                if (selected.isEmpty()) {
                    chunks = emptyList(); resetChunkStates(emptyList())
                    val msg = L("ملقيناش أخبار. اتأكد من النت والمصادر المفعّلة وكلمات الحظر في الإعدادات.",
                        "No news found. Check your connection, enabled sources and blocked keywords in Settings.")
                    announce(msg); notifyIfBackgrounded(msg)
                } else if (!Summarizers.ready(settings)) {
                    // No summarizer configured: local script, still playable
                    // if a TTS provider (e.g. Android voice) is ready.
                    chunks = ChunkSplitter.splitChunks(
                        Gemini.localScript(selected, settings.dialect,
                            settings.greetingText, settings.signOffText),
                        settings.chunkMaxChars)
                    resetChunkStates(chunks)
                    withContext(Dispatchers.IO) {
                        HistoryStore.save(ctx, chunks, selected, settings.retentionDays)
                    }
                    historyRefresh++
                    val missing = Summarizers.config(settings).missingAr("sum")
                    completionFeedback(L(
                        "جبنا ${selected.size} خبر. $missing عشان التلخيص الذكي يشتغل — " +
                            if (TtsProviders.ready(settings))
                                "النص الأساسي جاهز وبنجهز صوته."
                            else "النص الأساسي جاهز تقراه تحت.",
                        "Fetched ${selected.size} stories. $missing so smart summarizing can work — " +
                            if (TtsProviders.ready(settings))
                                "the basic text is ready and we're preparing its voice."
                            else "the basic text is ready to read below."))
                    if (TtsProviders.ready(settings)) {
                        awaitingFirstAudio = true; preload(0); preloadWindow(0)
                    }
                } else {
                    announce(L("بنلخص ${selected.size} خبر بـ ${Summarizers.config(settings).displayName}…",
                        "Summarizing ${selected.size} stories with ${Summarizers.config(settings).displayName}…"))
                    val inputText = editorPromptText + "\n" + selected.joinToString("\n") { it.title + it.description }
                    val rawChunks = withContext(Dispatchers.IO) {
                        Summarizers.summarize(settings, selected)
                    }
                    chunks = ChunkSplitter.splitChunks(rawChunks, settings.chunkMaxChars)
                    resetChunkStates(chunks)
                    val outText = chunks.joinToString("\n") { it.text }
                    val audioSec = (outText.length / 13.0).toInt()
                    settings.usageBriefings += 1
                    settings.usageInputTokens += UsageEstimate.tokensApprox(inputText)
                    settings.usageOutputTokens += UsageEstimate.tokensApprox(outText)
                    settings.usageAudioSeconds += audioSec
                    settings.lastUsageNote = UsageEstimate.note(
                        Summarizers.modelAr(settings), inputText, outText, audioSec,
                        Summarizers.config(settings).presetId,
                        Summarizers.config(settings).displayName)
                    withContext(Dispatchers.IO) {
                        HistoryStore.save(ctx, chunks, selected, settings.retentionDays)
                    }
                    historyRefresh++
                    if (TtsProviders.ready(settings)) {
                        announce(L("النشرة جاهزة: ${selected.size} خبر. بنجهز الصوت…",
                            "Briefing ready: ${selected.size} stories. Preparing the voice…"))
                        awaitingFirstAudio = true
                        preload(0); preloadWindow(0)
                    } else {
                        completionFeedback(L("النشرة جاهزة: ${selected.size} خبر. ",
                                "Briefing ready: ${selected.size} stories. ") +
                            TtsProviders.config(settings).missingAr("tts") + L(
                            " عشان تسمعها — النص جاهز تحت.",
                            " so you can hear it — the text is ready below."))
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                logError("Generate: ${e.message}")
                val msg = L("حصلت مشكلة: ${e.message}", "Something went wrong: ${e.message}")
                announce(msg); notifyIfBackgrounded(msg)
                if (stories.isNotEmpty()) {
                    chunks = Gemini.localScript(stories, settings.dialect,
                        settings.greetingText, settings.signOffText)
                    resetChunkStates(chunks)
                    awaitingFirstAudio = TtsProviders.ready(settings)
                    if (awaitingFirstAudio) { preload(0); preloadWindow(0) }
                }
            } finally { busy = false }
        }
    }

    fun loadHistoryEntry(entry: HistoryEntry) {
        singleLink = ""; singleTitle = ""
        generationId++; awaitingFirstAudio = false
        preloadJobs.values.forEach { it.cancel() }; preloadJobs.clear()
        controller?.stop(); controller?.clearMediaItems()
        current = -1; playing = false; playlistStart = -1; playlistEnd = -1
        stories = entry.stories; chunks = entry.chunks; failures = emptyList()
        resetChunkStates(chunks)
        screen = Screen.Home
        announce(L("فتحنا نشرة ${fmtTime(entry.createdAt)} — ${entry.storyCount} خبر.",
            "Opened the briefing from ${fmtTime(entry.createdAt)} — ${entry.storyCount} stories."))
        if (TtsProviders.ready(settings)) { preload(0); preloadWindow(0) }
    }

    // ---------- Latest news + article + single-item summary ----------

    fun refreshLatest() {
        if (latestLoading) return
        latestLoading = true; latestError = ""
        latestStatus = L("بنجيب آخر الأخبار من المصادر المفعّلة…",
            "Fetching the latest news from your enabled sources…")
        announceOnly(latestStatus)
        scope.launch {
            try {
                val (all, fails) = fetchFeeds()
                latestFailures = fails
                val prepared = LatestNewsLogic.prepare(all,
                    KeywordFilter.parse(settings.blockKeywords),
                    dedupe = settings.dedupeEnabled,
                    sensitivity = settings.dedupeSensitivity.toDouble())
                latestStories = prepared
                latestLoadedAt = System.currentTimeMillis()
                if (prepared.isEmpty()) {
                    latestError = if (fails.isNotEmpty()) L(
                        "المصادر معرفتش ترد. اتأكد من النت، أو فعّل مصادر تانية من الإعدادات، وحاول تاني.",
                        "The sources didn't respond. Check your connection, or enable other sources in Settings, then try again.")
                    else L("المصادر ردت بس مفيش أخبار دلوقتي. حاول تاني بعد شوية.",
                        "Sources responded but there is no news right now. Try again in a bit.")
                    latestStatus = latestError
                    announceOnly(latestStatus); notifyIfBackgrounded(latestStatus)
                } else {
                    val newest = prepared.first()
                    latestStatus = L("وصلنا ${prepared.size} خبر، الأحدث الأول. " +
                        "أحدث خبر ${LatestNewsLogic.relativeTime(newest.publishedAt, System.currentTimeMillis())} " +
                        "من ${newest.source}." +
                        if (fails.isNotEmpty())
                            " ${fails.size} مصدر معرفناش نجيب منه المرة دي." else "",
                        "Got ${prepared.size} stories, newest first. " +
                        "The newest is ${LatestNewsLogic.relativeTime(newest.publishedAt, System.currentTimeMillis())} " +
                        "from ${newest.source}." +
                        if (fails.isNotEmpty())
                            " ${fails.size} source(s) couldn't be fetched this time." else "")
                    announceOnly(latestStatus); haptic(); notifyIfBackgrounded(latestStatus)
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                logError("Latest: ${e.message}")
                latestError = L("حصلت مشكلة وإحنا بنجيب الأخبار: ${e.message}",
                    "Something went wrong while fetching the news: ${e.message}")
                latestStatus = latestError
                announceOnly(latestStatus); notifyIfBackgrounded(latestStatus)
            } finally { latestLoading = false }
        }
    }

    fun openArticle(index: Int, story: Story) {
        latestReturnIndex = index
        articleStory = story
        articleText = story.description
        articleNote = ""; articleLoading = true
        articleStatus = L("بنجيب نص الخبر الكامل من ${story.source}…",
            "Fetching the full story text from ${story.source}…")
        screen = Screen.Article
        val gen = ++articleGen
        scope.launch {
            val full = withContext(Dispatchers.IO) { ArticleExtractor.fullText(story) }
            if (gen != articleGen) return@launch
            articleLoading = false
            if (full.length > story.description.length) {
                articleText = full
                val paras = LatestNewsLogic.paragraphs(full).size
                articleStatus = L("نص الخبر الكامل جاهز تحت في $paras فقرة. " +
                    "أو دوس «اسمع ملخص صوتي» عشان تسمعه ملخص.",
                    "The full story is ready below in $paras paragraphs. " +
                    "Or tap Listen to hear it summarized.")
            } else {
                articleText = full.ifBlank { story.description }
                articleNote = if (articleText.isNotBlank()) L(
                    "ده النص اللي المصدر بعته مع الخبر؛ معرفناش نجيب نص أطول من صفحة الخبر.",
                    "This is the text the source sent with the story; we couldn't fetch a longer text from the story page.")
                else ""
                articleStatus = if (articleText.isNotBlank()) L(
                    "النص المتاح جاهز تحت. أو دوس «اسمع ملخص صوتي» عشان تسمعه ملخص.",
                    "The available text is ready below. Or tap Listen to hear it summarized.")
                else L("مفيش نص متاح للخبر ده. تقدر تفتح الخبر الأصلي أو تسمع ملخصه الصوتي.",
                    "No text is available for this story. Open the original, or hear its voice summary.")
            }
            announceOnly(articleStatus)
        }
    }

    fun listenSummary(story: Story) {
        val key = storyKey(story)
        if (summaryBusyLink == key) return
        val c0 = controller
        if (singleLink == key && c0 != null && c0.mediaItemCount > 0) {
            if (playing) { c0.pause(); playing = false
                announceOnly(L("وقفنا ملخص الخبر مؤقتًا.", "Paused the story summary.")) }
            else { c0.play(); playing = true
                announceOnly(L("بنكمّل ملخص خبر: ${story.title}",
                    "Resuming the summary of: ${story.title}")) }
            return
        }
        if (!TtsProviders.ready(settings)) {
            val msg = TtsProviders.config(settings).missingAr("tts") + L(
                " عشان تسمع ملخص صوتي. تقدر تقرا الخبر نصيًا دلوقتي، " +
                "أو اختر صوت الجهاز من الإعدادات وبيشتغل من غير مفتاح.",
                " to hear a voice summary. You can read the story as text now, " +
                "or pick the device voice in Settings — it works with no key.")
            latestStatus = msg
            if (articleStory?.let { storyKey(it) } == key) articleStatus = msg
            announceOnly(msg)
            return
        }
        fun setBoth(msg: String) {
            latestStatus = msg
            if (articleStory?.let { storyKey(it) } == key) articleStatus = msg
        }
        summaryBusyLink = key
        scope.launch {
            try {
                val bestText = if (articleStory?.let { storyKey(it) } == key &&
                    articleText.length > story.description.length) articleText
                else story.description
                val cacheKey = "$key|${settings.dialect}|${settings.tone}|" +
                    "${Summarizers.config(settings).presetId}|${Summarizers.modelAr(settings)}|" +
                    settings.summaryLength
                var summary = summaryCache[cacheKey]
                if (summary == null) {
                    val enriched = if (bestText.length < 280 && settings.extractArticles)
                        withContext(Dispatchers.IO) { ArticleExtractor.enrich(story) }
                    else story.copy(description = bestText)
                    summary = if (Summarizers.ready(settings)) {
                        setBoth(L("بنلخص خبر «${story.title}» بـ ${Summarizers.config(settings).displayName}…",
                            "Summarizing \u201C${story.title}\u201D with ${Summarizers.config(settings).displayName}…"))
                        announceOnly(latestStatus)
                        withContext(Dispatchers.IO) {
                            Summarizers.summarizeOne(settings, enriched)
                        }.also {
                            settings.usageInputTokens +=
                                UsageEstimate.tokensApprox(enriched.title + enriched.description)
                            settings.usageOutputTokens += UsageEstimate.tokensApprox(it)
                        }
                    } else {
                        // No summarizer: read the feed text itself, announced.
                        setBoth(L("مفيش خدمة تلخيص مهيأة، فهنقرا نص الخبر زي ما هو…",
                            "No summarizer is set up, so we'll read the story text as it is…"))
                        announceOnly(latestStatus)
                        Gemini.parseOneSummary("", enriched)
                    }
                    summaryCache[cacheKey] = summary
                }
                val chunk = Chunk(story.title, story.source, summary, story.link)
                val file = cacheFile(chunk)
                if (!file.exists() || file.length() == 0L) {
                    setBoth(L("بنجهز صوت ملخص الخبر…", "Preparing the summary voice…"))
                    announceOnly(latestStatus)
                    synthesizeToCache(chunk, file)
                    settings.usageAudioSeconds += (summary.length / 13.0).toInt()
                }
                val c = controller
                    ?: throw IllegalStateException(L("مشغّل الصوت لسه بيجهز، دوس تاني.",
                        "The player is still starting; tap again."))
                singleLink = key; singleTitle = story.title
                c.setMediaItem(chunkMediaItem(file, chunk, -1))
                c.setPlaybackSpeed(settings.speed)
                c.prepare(); c.play()
                playing = true
                setBoth(L("بيتذاع دلوقتي ملخص خبر: ${story.title}",
                    "Now playing the summary of: ${story.title}"))
                announceOnly(latestStatus); haptic(); notifyIfBackgrounded(latestStatus)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                logError("Single summary: ${e.message}")
                val msg = L("مشكلة في الملخص الصوتي: ${e.message} تقدر تحاول تاني أو تقرا الخبر نصيًا.",
                    "Voice summary problem: ${e.message} Try again, or read the story as text.")
                setBoth(msg); announceOnly(msg); notifyIfBackgrounded(msg)
            } finally {
                if (summaryBusyLink == key) summaryBusyLink = ""
            }
        }
    }

    fun shareArticle(story: Story) {
        val text = buildString {
            append(story.title)
            if (articleText.isNotBlank()) append("\n\n").append(articleText)
            else if (story.description.isNotBlank()) append("\n\n").append(story.description)
            if (story.link.isNotBlank()) append("\n\n").append(story.link)
        }
        val share = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, story.title)
            putExtra(Intent.EXTRA_TEXT, text)
        }
        ctx.startActivity(Intent.createChooser(share, L("شارك الخبر", "Share story")))
    }

    fun shareTranscript() {
        val text = chunks.joinToString("\n\n") { "${it.title}\n${it.text}" }
        val share = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, L("نشرة صوت الأخبار", "Sawt Al-Akhbar briefing"))
            putExtra(Intent.EXTRA_TEXT, text)
        }
        ctx.startActivity(Intent.createChooser(share, L("شارك نص النشرة", "Share briefing text")))
    }

    fun shareAudio() {
        scope.launch {
            try {
                val ready = chunks.indices.filter { cacheFile(chunks[it]).exists() }
                if (ready.isEmpty()) {
                    announce(L("الصوت لسه مش جاهز للمشاركة. شغّل النشرة الأول عشان الأجزاء تتجهز.",
                        "Audio isn't ready to share yet. Play the briefing first so the parts prepare."))
                    return@launch
                }
                val ext = TtsProviders.extension(settings)
                val file = withContext(Dispatchers.IO) {
                    val dir = File(ctx.cacheDir, "shared").apply { mkdirs() }
                    val out = File(dir, "sawt-akhbar-briefing.$ext")
                    val parts = ready.map { cacheFile(chunks[it]).readBytes() }
                    if (ext == "wav") {
                        // Concatenate WAV chunks: keep first header, append data.
                        val dataSize = parts.sumOf { (it.size - 44).coerceAtLeast(0) }
                        out.outputStream().use { os ->
                            val header = parts.first().copyOf(44)
                            fun put32(off: Int, v: Int) {
                                header[off] = (v and 0xff).toByte()
                                header[off + 1] = (v shr 8 and 0xff).toByte()
                                header[off + 2] = (v shr 16 and 0xff).toByte()
                                header[off + 3] = (v shr 24 and 0xff).toByte()
                            }
                            put32(4, 36 + dataSize); put32(40, dataSize)
                            os.write(header)
                            parts.forEach { if (it.size > 44) os.write(it, 44, it.size - 44) }
                        }
                    } else {
                        // MP3/other frame formats concatenate acceptably.
                        out.outputStream().use { os -> parts.forEach { os.write(it) } }
                    }
                    out
                }
                val uri = FileProvider.getUriForFile(ctx, "com.sawtmasr.app.fileprovider", file)
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = when (ext) {
                        "wav" -> "audio/wav"; "mp3" -> "audio/mpeg"
                        "opus" -> "audio/opus"; "aac" -> "audio/aac"
                        "flac" -> "audio/flac"; else -> "audio/*"
                    }
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, L("نشرة صوت الأخبار", "Sawt Al-Akhbar briefing"))
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                ctx.startActivity(Intent.createChooser(share, L("شارك صوت النشرة", "Share briefing audio")))
            } catch (e: Exception) {
                logError("Share audio: ${e.message}")
                announce(L("مشكلة في مشاركة الصوت: ${e.message}",
                    "Audio sharing problem: ${e.message}"))
            }
        }
    }

    DisposableEffect(controller) {
        val c = controller ?: return@DisposableEffect onDispose {}
        val listener = object : Player.Listener {
            override fun onMediaItemTransition(
                mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                val idx = mediaItem?.mediaId?.toIntOrNull() ?: return
                if (idx != current && idx in chunks.indices) {
                    current = idx
                    status = L("بيتذاع دلوقتي: ${chunks[idx].title}",
                        "Now playing: ${chunks[idx].title}")
                    preloadWindow(idx)
                }
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED && singleLink.isNotBlank()) {
                    playing = false
                    val doneTitle = singleTitle
                    singleLink = ""; singleTitle = ""
                    val msg = L("خلص ملخص الخبر: $doneTitle",
                        "Finished the summary of: $doneTitle")
                    latestStatus = msg; articleStatus = msg
                    announceOnly(msg); haptic(); notifyIfBackgrounded(msg)
                } else if (state == Player.STATE_ENDED && current >= 0) {
                    if (current + 1 < chunks.size) playChunk(current + 1)
                    else { playing = false
                        announce(L("خلصت النشرة. يومك سعيد.",
                            "Briefing finished. Have a good day.")) }
                }
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onPlayerError(error: PlaybackException) {
                logError("Player: ${error.message}")
                announce(L("مشكلة في التشغيل: ${error.message}",
                    "Playback problem: ${error.message}")); playing = false
            }
        }
        c.addListener(listener)
        onDispose { c.removeListener(listener) }
    }
    SideEffect {
        PlaybackService.onChunkCommand = { next -> if (next) nextChunk() else prevChunk() }
    }
    LaunchedEffect(initialAction) {
        if (initialAction == "generate" && settings.onboarded) {
            screen = Screen.Home; generate()
        }
        if (initialAction == "settings") { settingsInitialPage = "menu"; screen = Screen.Settings }
        if (initialAction == "latest" && settings.onboarded) {
            screen = Screen.Latest
            if (latestStories.isEmpty() && !latestLoading) refreshLatest()
        }
    }

    fun openLatest() {
        latestReturnIndex = -1
        screen = Screen.Latest
        if (latestStories.isEmpty() && !latestLoading) refreshLatest()
    }
    fun playPause() {
        val c = controller
        when {
            singleLink.isNotBlank() && c != null && c.mediaItemCount > 0 -> {
                if (playing) { c.pause(); playing = false }
                else { c.play(); playing = true }
            }
            playing -> { c?.pause(); playing = false }
            c != null && c.playbackState == Player.STATE_ENDED -> playChunk(0)
            current in chunks.indices && c != null && c.mediaItemCount > 0 -> {
                c.play(); playing = true
            }
            chunks.isNotEmpty() -> playChunk(if (current in chunks.indices) current else 0)
            else -> generate()
        }
    }

    // v2.0.1 root-cause fix: the tab bar used to live INSIDE HomeScreen
    // with Home hard-coded selected, so opening Settings destroyed the
    // focused tab node and the tabs vanished — TalkBack's highlight had
    // nowhere correct to land. Navigation now lives at app level, always
    // visible on the four main screens, selected state derived from the
    // actual screen, and each screen moves focus to its heading after
    // the transition (see focusHeadingOnAppear).
    val wideNav = LocalConfiguration.current.screenWidthDp >= 840
    val showNav = screen != Screen.Onboarding
    val selectedTab = when (screen) {
        Screen.Home -> 0
        Screen.Latest, Screen.Article -> 1
        Screen.History -> 2
        Screen.Settings -> 3
        Screen.Onboarding -> 0
    }
    val navItems = listOf(
        Icons.Filled.Home to L("الرئيسية", "Home"),
        Icons.Filled.Newspaper to L("آخر الأخبار", "Latest"),
        Icons.Filled.History to L("السجل", "History"),
        Icons.Filled.Settings to L("الإعدادات", "Settings"))
    fun navTo(index: Int) {
        when (index) {
            0 -> {
                if (screen == Screen.Settings) {
                    refreshChunkStates()
                    if (chunks.isNotEmpty() && TtsProviders.ready(settings)) {
                        if (current < 0) { preload(0); preloadWindow(0) }
                        else preloadWindow(current)
                    }
                }
                screen = Screen.Home
            }
            1 -> openLatest()
            2 -> screen = Screen.History
            3 -> { settingsInitialPage = "menu"; screen = Screen.Settings }
        }
        onUiChanged()
    }
    Row(Modifier.fillMaxSize()) {
        if (showNav && wideNav) NavigationRail {
            Spacer(Modifier.height(24.dp))
            navItems.forEachIndexed { i, (icon, label) ->
                NavigationRailItem(selected = selectedTab == i,
                    onClick = { navTo(i) },
                    icon = { Icon(icon, contentDescription = null) },
                    label = { Text(label) })
            }
        }
        Column(Modifier.weight(1f).fillMaxSize()) {
            Box(Modifier.weight(1f)) {
    AnimatedContent(targetState = screen, label = "screen",
        transitionSpec = {
            if (settings.reducedMotion) fadeIn() togetherWith fadeOut()
            else fadeIn() togetherWith fadeOut()
        }) { target ->
        when (target) {
            Screen.Onboarding -> OnboardingScreen(settings,
                onDone = {
                    settings.onboarded = true; screen = Screen.Home; onUiChanged()
                },
                announce = { announce(it) }, onUiChanged = onUiChanged)
            Screen.Settings -> SettingsScreen(settings, onThemeChange,
                initialPage = settingsInitialPage,
                onBack = {
                    settingsInitialPage = "menu"
                    screen = Screen.Home; refreshChunkStates(); onUiChanged()
                    if (chunks.isNotEmpty() && TtsProviders.ready(settings)) {
                        if (current < 0) { preload(0); preloadWindow(0) }
                        else preloadWindow(current)
                    }
                },
                onOpenOnboarding = { screen = Screen.Onboarding },
                announce = { announceOnly(it) },
                onPreviewVoice = { voice ->
                    if (TtsProviders.ready(settings)) { singleLink = ""; singleTitle = "" }
                    previewVoice(ctx, settings, controller, voice, scope,
                        ::announceOnly, ::synthesizeToCache)
                },
                onUiChanged = onUiChanged)
            Screen.History -> HistoryScreen(settings, historyRefresh,
                onBack = { screen = Screen.Home },
                onOpen = { loadHistoryEntry(it) },
                onChanged = { historyRefresh++ },
                announce = { announceOnly(it) })
            Screen.Latest -> LatestNewsScreen(
                stories = latestStories, loading = latestLoading, error = latestError,
                failures = latestFailures, status = latestStatus, loadedAt = latestLoadedAt,
                listState = latestListState, returnIndex = latestReturnIndex,
                summaryBusyLink = summaryBusyLink,
                playingLink = if (singleLink.isNotBlank()) singleLink else "",
                playing = playing,
                verboseSource = settings.verboseSource,
                verboseTime = settings.verboseTime,
                verbosePosition = settings.verbosePosition,
                onBack = { screen = Screen.Home },
                onRefresh = { refreshLatest() },
                onOpen = { i, st -> openArticle(i, st) },
                onListen = { listenSummary(it) })
            Screen.Article -> {
                val st = articleStory
                if (st == null) {
                    LaunchedEffect(Unit) { screen = Screen.Latest }
                } else ArticleScreen(
                    story = st, text = articleText, loadingText = articleLoading,
                    fallbackNote = articleNote, status = articleStatus,
                    summaryBusy = summaryBusyLink == storyKey(st),
                    isPlayingThis = singleLink == storyKey(st), playing = playing,
                    onBack = { screen = Screen.Latest },
                    onListen = { listenSummary(st) },
                    onShare = { shareArticle(st) })
            }
            Screen.Home -> HomeScreen(
                settings = settings, status = status, busy = busy, stories = stories,
                chunks = chunks, failures = failures, current = current, playing = playing,
                chunkStates = chunkStates, chunkErrors = chunkErrors,
                positionMs = positionMs, durationMs = durationMs,
                singleTitle = singleTitle,
                onGenerate = { generate() },
                onPlayPause = { playPause() },
                onNext = { nextChunk() }, onPrev = { prevChunk() },
                onPlayChunk = { playChunk(it) }, onRetryChunk = { retryChunk(it) },
                onOpenSettings = { settingsInitialPage = "menu"; screen = Screen.Settings },
                onOpenUpdates = { settingsInitialPage = "updates"; screen = Screen.Settings },
                updateVersion = availableUpdate?.versionName ?: "",
                onOpenLatest = { openLatest() },
                onOpenHistory = { screen = Screen.History },
                onShareText = { shareTranscript() }, onShareAudio = { shareAudio() },
                onSeek = { frac ->
                    controller?.let {
                        if (it.duration > 0) it.seekTo((it.duration * frac).toLong())
                    }
                },
                editorReasons = editorReasons,
                announce = { announceOnly(it) },
                onSkip = { deltaSec ->
                    controller?.let {
                        val target = (it.currentPosition + deltaSec * 1000L)
                            .coerceIn(0, if (it.duration > 0) it.duration else Long.MAX_VALUE)
                        it.seekTo(target)
                        announceOnly(if (deltaSec > 0) L("قدّمنا ${deltaSec} ثانية",
                                "Skipped forward ${deltaSec} seconds")
                            else L("رجعنا ${-deltaSec} ثانية",
                                "Skipped back ${-deltaSec} seconds"))
                    }
                }
            )
        }
            }
            }
            if (showNav && !wideNav) {
                // Mini-player above the tab bar while audio exists.
                val miniTitle = when {
                    singleTitle.isNotBlank() -> singleTitle
                    current in chunks.indices -> chunks[current].title
                    chunks.isNotEmpty() -> L("نشرة النهارده جاهزة",
                        "Today's briefing is ready")
                    else -> ""
                }
                if (miniTitle.isNotBlank() && screen != Screen.Home) {
                    Surface(tonalElevation = 6.dp, shadowElevation = 6.dp,
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (playing) Icons.Filled.GraphicEq
                                 else Icons.Filled.Mic,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(miniTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1)
                                Text(if (playing) L("بيتذاع دلوقتي", "Now playing")
                                     else L("واقف مؤقتًا", "Paused"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            FilledIconButton(onClick = { playPause() },
                                modifier = Modifier.size(60.dp)
                                    .semantics { contentDescription =
                                        if (playing) L("إيقاف مؤقت", "Pause")
                                        else L("تشغيل", "Play") }) {
                                Icon(if (playing) Icons.Filled.Pause
                                     else Icons.Filled.PlayArrow,
                                    contentDescription = null, Modifier.size(30.dp))
                            }
                        }
                    }
                }
                // No custom semantics on items: Material's selectable
                // semantics announce label + selected state correctly.
                // (v2.0.0 overrode stateDescription, masking "selected".)
                NavigationBar {
                    navItems.forEachIndexed { i, (icon, label) ->
                        NavigationBarItem(selected = selectedTab == i,
                            onClick = { navTo(i) },
                            icon = { Icon(icon, contentDescription = null) },
                            label = { Text(label) },
                            alwaysShowLabel = true,
                            modifier = Modifier.heightIn(min = 64.dp))
                    }
                }
            }
        }
    }
}

/** Voice preview for the selected TTS provider (cached per provider+voice). */
fun previewVoice(ctx: Context, settings: Settings, controller: MediaController?,
                 voiceOverride: String?, scope: kotlinx.coroutines.CoroutineScope,
                 announce: (String) -> Unit,
                 synthesize: suspend (Chunk, File) -> Unit) {
    if (!TtsProviders.ready(settings)) {
        announce(TtsProviders.config(settings).missingAr("tts") + tr(
            " عشان تسمع معاينة الصوت.", " to hear a voice preview."))
        return
    }
    val voiceName = voiceOverride ?: TtsProviders.config(settings).voice
        .ifBlank { TtsProviders.config(settings).displayName }
    val sample = if (settings.dialect == "english")
        "Welcome to Sawt Al-Akhbar. This is a preview of the $voiceName voice, " +
            "reading today's news briefing."
    else "أهلاً بيك في صوت الأخبار. دي معاينة لصوت $voiceName، ودي نشرة أخبار النهارده."
    val key = MessageDigest.getInstance("SHA-256")
        .digest("preview|${TtsProviders.fingerprint(settings)}|$voiceName|${settings.dialect}"
            .toByteArray())
        .joinToString("") { "%02x".format(it) }
    val file = File(File(ctx.cacheDir, "audio").apply { mkdirs() },
        "$key.${TtsProviders.extension(settings)}")
    scope.launch {
        try {
            announce(tr("بنجهز معاينة صوت $voiceName…",
                "Preparing a preview of the $voiceName voice…"))
            if (!file.exists() || file.length() == 0L) {
                if (voiceOverride != null &&
                    TtsProviders.config(settings).presetId == "gemini") {
                    val audio = withContext(Dispatchers.IO) {
                        Gemini.synthesize(settings.apiKey, settings.ttsModel,
                            voiceOverride, settings.style, sample)
                    }
                    withContext(Dispatchers.IO) { file.writeBytes(audio) }
                } else {
                    synthesize(Chunk(tr("معاينة صوت $voiceName", "Voice preview: $voiceName"),
                        tr("صوت الأخبار", "Sawt Al-Akhbar"), sample, ""), file)
                }
            }
            val c = controller
            if (c == null) { announce(tr("المشغّل لسه بيجهز، حاول تاني.",
                "The player is still starting; try again.")); return@launch }
            c.setMediaItem(chunkMediaItem(file,
                Chunk(tr("معاينة صوت $voiceName", "Voice preview: $voiceName"),
                    tr("صوت الأخبار", "Sawt Al-Akhbar"), sample, ""), -1))
            c.prepare(); c.play()
            announce(tr("بيتذاع دلوقتي: معاينة صوت $voiceName",
                "Now playing: preview of the $voiceName voice"))
        } catch (e: Exception) {
            ErrorLog.log(ctx, "Voice preview: ${e.message}")
            announce(tr("مشكلة في معاينة الصوت: ${e.message}",
                "Voice preview problem: ${e.message}"))
        }
    }
}

// ================= Home =================

/**
 * Home: hero identity card, big Listen + Latest actions low on the screen
 * (one-handed reach), now-playing player card with waveform artwork area
 * and chapter list, bottom navigation (rail on wide/tablet/foldable
 * widths) and a mini-player above it while audio exists. Simple mode is
 * calm and premium: hero, two big actions, player, transcript — profiles
 * and story lists live in Advanced. Every icon has a text label; status
 * is never color-only.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    settings: Settings, status: String, busy: Boolean, stories: List<Story>,
    chunks: List<Chunk>, failures: List<String>, current: Int, playing: Boolean,
    chunkStates: List<ChunkAudioState>, chunkErrors: List<String>,
    positionMs: Long, durationMs: Long, singleTitle: String,
    onGenerate: () -> Unit, onPlayPause: () -> Unit, onNext: () -> Unit,
    onPrev: () -> Unit, onPlayChunk: (Int) -> Unit, onRetryChunk: (Int) -> Unit,
    onOpenSettings: () -> Unit, onOpenHistory: () -> Unit, onOpenLatest: () -> Unit,
    updateVersion: String = "", onOpenUpdates: () -> Unit = {},
    onShareText: () -> Unit, onShareAudio: () -> Unit, onSeek: (Float) -> Unit,
    editorReasons: List<String> = emptyList(),
    announce: (String) -> Unit = {},
    onSkip: (Int) -> Unit
) {
    val ctx = LocalContext.current
    val lang = LocalUiLang.current
    val simple = settings.uiMode != "advanced"
    val target = if (settings.largeTargets) 72.dp else 60.dp
    var profileRefresh by remember { mutableIntStateOf(0) }
    @Suppress("UNUSED_EXPRESSION") profileRefresh
    val readyCount = chunkStates.count { it == ChunkAudioState.Ready }
    val generatingAudio = chunkStates.any { it == ChunkAudioState.Generating }
    val estMinutes = if (chunks.isEmpty()) 0
        else maxOf(1, (chunks.sumOf { it.text.length } / 780.0).toInt())
    // Navigation lives at app level (v2.0.1); Home keeps only content.

    Scaffold { padding ->
            LazyColumn(
                Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item { Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars)) }
                // ---- Hero ----
                item {
                    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge,
                        colors = CardDefaults.cardColors(containerColor = Color.Transparent)) {
                        Box(Modifier.background(Brush.linearGradient(
                            listOf(Brand.TealDeep, Brand.Teal, Brand.TealBright)))) {
                            Column(Modifier.padding(22.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(56.dp).clip(CircleShape)
                                        .background(Brand.Amber),
                                        contentAlignment = Alignment.Center) {
                                        Icon(Icons.Filled.Mic, contentDescription = null,
                                            tint = Brand.TealDeep, modifier = Modifier.size(32.dp))
                                    }
                                    Spacer(Modifier.width(14.dp))
                                    Column {
                                        Text(tr("صوت الأخبار", "Sawt Al-Akhbar"),
                                            color = Color.White,
                                            style = MaterialTheme.typography.headlineLarge,
                                            modifier = Modifier.focusHeadingOnAppear("home"))
                                        Text(tr("أخبار ${Regions.byId(settings.regionId).displayName} والعالم، بصوتك المفضل",
                                                "News from ${Regions.byId(settings.regionId).displayName} and the world, in your favourite voice"),
                                            color = Color.White.copy(alpha = 0.88f),
                                            style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                                Text("${greeting(lang)}  •  ${fmtDateLong()}",
                                    color = Brand.Amber,
                                    style = MaterialTheme.typography.titleMedium)
                                Text(when {
                                    chunks.isNotEmpty() -> tr(
                                        "نشرة جاهزة: ${stories.size} خبر • حوالي $estMinutes دقيقة • صوت ${TtsProviders.config(settings).displayName}",
                                        "Briefing ready: ${stories.size} stories • about $estMinutes min • voice ${TtsProviders.config(settings).displayName}")
                                    else -> tr(
                                        "أحدث الأخبار من مصادرك، ملخصة ومتذاعة بصوت طبيعي — بأي خدمة تلخيص وصوت تختارها.",
                                        "The latest news from your sources, summarized and read aloud — with any summarizer and voice you choose.")
                                }, color = Color.White.copy(alpha = 0.94f),
                                    style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
                // ---- Update available (v1.1.0 self-update) ----
                if (updateVersion.isNotBlank()) item {
                    val line = tr(
                        "تحديث متوفر: $updateVersion. دوس عشان تنزّل وتثبّت الإصدار الجديد",
                        "Update available: $updateVersion. Tap to download and install the new version")
                    Card(Modifier.fillMaxWidth()
                            .clickable(role = Role.Button, onClick = onOpenUpdates)
                            .semantics(mergeDescendants = true) { contentDescription = line },
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                        Row(Modifier.padding(16.dp).heightIn(min = 56.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.SystemUpdate, contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(tr("تحديث متوفر: $updateVersion",
                                        "Update available: $updateVersion"),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer)
                                Text(tr("دوس عشان تنزّل وتثبّت الإصدار الجديد",
                                        "Tap to download and install the new version"),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer)
                            }
                        }
                    }
                }
                // ---- Profiles (advanced) ----
                if (!simple) item {
                    Text(tr("الملف الشخصي", "Profile"),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() })
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 6.dp)) {
                        items(Profiles.all(settings)) { p ->
                            // Native selectable semantics announce the
                            // selected state; no stateDescription override
                            // (that masked "selected" in v2.0.0).
                            FilterChip(selected = settings.activeProfile == p.id,
                                onClick = {
                                    Profiles.apply(settings, p); profileRefresh++
                                    announce(tr("فعّلت ملف ${p.displayName}",
                                        "Profile ${p.displayName} activated"))
                                },
                                label = { Text(p.displayName) },
                                modifier = Modifier.heightIn(min = 52.dp))
                        }
                    }
                }
                // ---- Primary actions (large, labelled, low) ----
                item {
                    Button(onClick = onGenerate, enabled = !busy,
                        modifier = Modifier.fillMaxWidth()
                            .height(if (settings.largeTargets) 84.dp else 72.dp)
                            .semantics { contentDescription =
                                tr(lang, "اعمل واسمع نشرة النهارده", "Make and listen to today's briefing") },
                        shape = MaterialTheme.shapes.large) {
                        Icon(Icons.Filled.Mic, contentDescription = null, Modifier.size(30.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(if (busy) tr("بنجهز النشرة…", "Preparing your briefing…")
                             else tr("اعمل نشرة النهارده", "Make today's briefing"),
                            style = MaterialTheme.typography.titleLarge)
                    }
                    OutlinedButton(onClick = onOpenLatest,
                        modifier = Modifier.fillMaxWidth()
                            .height(if (settings.largeTargets) 76.dp else 64.dp)
                            .padding(top = 10.dp)
                            .semantics { contentDescription = tr(lang,
                                "افتح آخر الأخبار: أحدث الأخبار، الأحدث الأول. افتح أي خبر عشان تقراه، أو اسمع ملخصه الصوتي",
                                "Open latest news, newest first. Open a story to read it or hear its summary") },
                        shape = MaterialTheme.shapes.large) {
                        Icon(Icons.Filled.Newspaper, contentDescription = null, Modifier.size(28.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(tr("آخر الأخبار", "Latest news"),
                            style = MaterialTheme.typography.titleLarge)
                    }
                    AnimatedVisibility(busy && !settings.reducedMotion,
                        enter = fadeIn(), exit = fadeOut()) {
                        Column(Modifier.padding(top = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            LinearProgressIndicator(Modifier.fillMaxWidth()
                                .semantics { contentDescription = tr("جاري تجهيز النشرة", "Preparing the briefing") })
                            repeat(3) {
                                Box(Modifier.fillMaxWidth().height(18.dp)
                                    .clip(MaterialTheme.shapes.small)
                                    .background(MaterialTheme.colorScheme.surfaceVariant))
                            }
                        }
                    }
                    if (busy && settings.reducedMotion) {
                        LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 10.dp)
                            .semantics { contentDescription = tr("جاري تجهيز النشرة", "Preparing the briefing") })
                    }
                    Text(status, Modifier.padding(top = 10.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodyLarge)
                    failures.forEach {
                        Row(Modifier.padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.WarningAmber, contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(it, color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (chunks.isNotEmpty() && TtsProviders.ready(settings)) {
                        Text(tr("الصوت الجاهز: $readyCount من ${chunks.size} جزء" +
                            if (generatingAudio) " — ولسه بنجهز الباقي في الخلفية" else "",
                            "Voice ready: $readyCount of ${chunks.size} parts" +
                            if (generatingAudio) " — still preparing the rest" else ""),
                            Modifier.padding(top = 6.dp),
                            style = MaterialTheme.typography.bodyMedium)
                        LinearProgressIndicator(
                            progress = { if (chunks.isEmpty()) 0f
                                else readyCount.toFloat() / chunks.size },
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                                .semantics { contentDescription = tr(
                                    "تقدم تجهيز الصوت: $readyCount من ${chunks.size}",
                                    "Voice preparation: $readyCount of ${chunks.size}") })
                    }
                    if (!Summarizers.ready(settings) && !TtsProviders.ready(settings) &&
                        chunks.isEmpty()) {
                        Card(Modifier.fillMaxWidth().padding(top = 10.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                            Row(Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Key, contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(tr("محتاج مفتاح خدمة عشان التلخيص والصوت يشتغلوا",
                                            "Add a provider key for summaries and voice"),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer)
                                    Text(tr("مفتاح Gemini مجاني، أو اختر صوت الجهاز من غير مفتاح خالص.",
                                            "A Gemini key is free — or pick the device voice, no key at all."),
                                        color = MaterialTheme.colorScheme.onSecondaryContainer)
                                }
                                Button(onClick = onOpenSettings,
                                    Modifier.heightIn(min = 56.dp)) {
                                    Text(tr("الإعدادات", "Settings"))
                                }
                            }
                        }
                    }
                }
                // ---- Now playing ----
                if (chunks.isNotEmpty()) item {
                    Card(Modifier.fillMaxWidth().then(
                            if (settings.reducedMotion) Modifier
                            else Modifier.animateContentSize()),
                        shape = MaterialTheme.shapes.extraLarge,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                        Column(Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            // Artwork / waveform area (decorative; title below
                            // carries the meaning for TalkBack).
                            Box(Modifier.fillMaxWidth().height(110.dp)
                                .clip(MaterialTheme.shapes.large)
                                .background(Brush.linearGradient(
                                    listOf(Brand.Teal, Brand.TealBright)))
                                .clearAndSetSemantics { },
                                contentAlignment = Alignment.Center) {
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    val heights = listOf(24, 44, 66, 38, 78, 52, 30, 70,
                                        46, 84, 58, 34, 64, 42, 74, 28, 54, 68, 40, 60)
                                    heights.forEachIndexed { i, h ->
                                        val active = playing &&
                                            (positionMs / 400).toInt() % heights.size == i
                                        Box(Modifier.width(6.dp)
                                            .height((if (active) h + 14 else h).dp)
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(if (active) Brand.Amber
                                                else Color.White.copy(alpha = 0.75f)))
                                    }
                                }
                            }
                            Text(if (current in chunks.indices) chunks[current].title
                                 else tr("نشرة صوت الأخبار", "Sawt Al-Akhbar briefing"),
                                style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.semantics { heading() })
                            Text(if (current in chunks.indices) tr(
                                    "الجزء ${current + 1} من ${chunks.size} • ${chunks[current].source} • سرعة ${settings.speed}x",
                                    "Part ${current + 1} of ${chunks.size} • ${chunks[current].source} • speed ${settings.speed}x")
                                 else tr("${chunks.size} جزء • حوالي $estMinutes دقيقة • سرعة ${settings.speed}x",
                                    "${chunks.size} parts • about $estMinutes min • speed ${settings.speed}x"),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (durationMs > 0) {
                                var scrub by remember(positionMs) {
                                    mutableFloatStateOf(positionMs.toFloat() / durationMs)
                                }
                                Slider(value = scrub, onValueChange = { scrub = it },
                                    onValueChangeFinished = { onSeek(scrub) },
                                    modifier = Modifier.fillMaxWidth()
                                        .semantics {
                                            contentDescription = tr("شريط تقدم الجزء الحالي",
                                                "Current part progress")
                                            stateDescription = tr(
                                                "وصلنا ${(scrub * 100).toInt()} في المية من الجزء",
                                                "${(scrub * 100).toInt()} percent through this part")
                                        })
                            }
                            Row(Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically) {
                                FilledTonalIconButton(onClick = onPrev,
                                    modifier = Modifier.size(target)
                                        .semantics { contentDescription = tr("الخبر اللي قبله", "Previous story") }) {
                                    Icon(Icons.Filled.SkipPrevious,
                                        contentDescription = null, Modifier.size(32.dp))
                                }
                                FilledTonalIconButton(
                                    onClick = { onSkip(-settings.skipSeconds) },
                                    modifier = Modifier.size(target)
                                        .semantics { contentDescription = tr(
                                            "ارجع ${settings.skipSeconds} ثانية",
                                            "Back ${settings.skipSeconds} seconds") }) {
                                    Icon(Icons.Filled.Replay10,
                                        contentDescription = null, Modifier.size(30.dp))
                                }
                                FilledIconButton(onClick = onPlayPause,
                                    modifier = Modifier.size(
                                        if (settings.largeTargets) 96.dp else 84.dp)
                                        .semantics { contentDescription =
                                            if (playing) tr("إيقاف مؤقت", "Pause")
                                            else tr("تشغيل النشرة", "Play the briefing") }) {
                                    Icon(if (playing) Icons.Filled.Pause
                                         else Icons.Filled.PlayArrow,
                                        contentDescription = null, Modifier.size(46.dp))
                                }
                                FilledTonalIconButton(
                                    onClick = { onSkip(settings.skipSeconds) },
                                    modifier = Modifier.size(target)
                                        .semantics { contentDescription = tr(
                                            "قدّم ${settings.skipSeconds} ثانية",
                                            "Forward ${settings.skipSeconds} seconds") }) {
                                    Icon(Icons.Filled.Forward10,
                                        contentDescription = null, Modifier.size(30.dp))
                                }
                                FilledTonalIconButton(onClick = onNext,
                                    modifier = Modifier.size(target)
                                        .semantics { contentDescription = tr("الخبر اللي بعده", "Next story") }) {
                                    Icon(Icons.Filled.SkipNext,
                                        contentDescription = null, Modifier.size(32.dp))
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = onShareText,
                                    Modifier.weight(1f).height(56.dp)
                                        .semantics { contentDescription = tr("شارك نص النشرة", "Share briefing text") }) {
                                    Icon(Icons.Filled.Share, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text(tr("شارك النص", "Share text"))
                                }
                                OutlinedButton(onClick = onShareAudio,
                                    Modifier.weight(1f).height(56.dp)
                                        .semantics { contentDescription = tr("شارك صوت النشرة كملف", "Share briefing audio as a file") }) {
                                    Icon(Icons.Filled.AudioFile, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text(tr("شارك الصوت", "Share audio"))
                                }
                            }
                            if (settings.lastUsageNote.isNotBlank() && !simple)
                                Text(settings.lastUsageNote,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                // ---- Chapters / transcript (captions for every audio) ----
                if (chunks.isNotEmpty()) {
                    item { SectionTitle(Icons.Filled.Article,
                        tr("أجزاء النشرة ونصها", "Briefing chapters & transcript")) }
                    itemsIndexed(chunks) { i, c ->
                        val state = chunkStates.getOrElse(i) { ChunkAudioState.NotStarted }
                        val stateText = when (state) {
                            ChunkAudioState.Ready -> tr("الصوت جاهز", "Voice ready")
                            ChunkAudioState.Generating ->
                                tr("الصوت بيتجهز…", "Preparing voice…")
                            ChunkAudioState.Failed -> tr(
                                "تجهيز الصوت فشل: ${chunkErrors.getOrElse(i) { "" }}",
                                "Voice preparation failed: ${chunkErrors.getOrElse(i) { "" }}")
                            ChunkAudioState.NotStarted ->
                                tr("الصوت لسه متجهزش", "Voice not prepared yet")
                        }
                        val isCurrent = i == current
                        Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor =
                                if (isCurrent) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerLow)) {
                            Column(Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(40.dp).clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary),
                                        contentAlignment = Alignment.Center) {
                                        if (isCurrent && playing)
                                            Icon(Icons.Filled.GraphicEq,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onPrimary)
                                        else Text("${i + 1}",
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            fontWeight = FontWeight.Bold)
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(c.title,
                                            style = MaterialTheme.typography.titleMedium)
                                        if (c.source.isNotBlank())
                                            Text(c.source,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Icon(when (state) {
                                        ChunkAudioState.Ready -> Icons.Filled.CheckCircle
                                        ChunkAudioState.Generating -> Icons.Filled.HourglassTop
                                        ChunkAudioState.Failed -> Icons.Filled.Error
                                        ChunkAudioState.NotStarted ->
                                            Icons.Filled.RadioButtonUnchecked
                                    }, contentDescription = null,
                                        tint = when (state) {
                                            ChunkAudioState.Ready ->
                                                MaterialTheme.colorScheme.primary
                                            ChunkAudioState.Failed ->
                                                MaterialTheme.colorScheme.error
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                                        })
                                }
                                Text(stateText, style = MaterialTheme.typography.bodySmall,
                                    color = if (state == ChunkAudioState.Failed)
                                        MaterialTheme.colorScheme.error
                                    else MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(c.text, style = MaterialTheme.typography.bodyLarge)
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TextButton(onClick = { onPlayChunk(i) },
                                        Modifier.heightIn(min = 52.dp)
                                            .semantics { contentDescription = tr(
                                                "اسمع الجزء ${i + 1}: ${c.title}",
                                                "Play part ${i + 1}: ${c.title}") }) {
                                        Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                        Text(tr("اسمع الجزء ده", "Play this part"))
                                    }
                                    if (state == ChunkAudioState.Failed)
                                        TextButton(onClick = { onRetryChunk(i) },
                                            Modifier.heightIn(min = 52.dp)
                                                .semantics { contentDescription = tr(
                                                    "أعد تجهيز صوت الجزء ${i + 1}",
                                                    "Retry preparing part ${i + 1}") }) {
                                            Icon(Icons.Filled.Replay, contentDescription = null)
                                            Text(tr("أعد المحاولة", "Retry"))
                                        }
                                    if (c.link.isNotBlank()) TextButton(onClick = {
                                        ctx.startActivity(Intent(Intent.ACTION_VIEW,
                                            Uri.parse(c.link)))
                                    }, Modifier.heightIn(min = 52.dp)
                                        .semantics { contentDescription = tr(
                                            "افتح الخبر الأصلي للجزء ${i + 1} في المتصفح",
                                            "Open the original story for part ${i + 1} in the browser") }) {
                                        Icon(Icons.Filled.OpenInNew, contentDescription = null)
                                        Text(tr("الخبر الأصلي", "Original story"))
                                    }
                                }
                            }
                        }
                    }
                }
                // ---- Selected stories (advanced) ----
                if (stories.isNotEmpty() && !simple) {
                    item { SectionTitle(Icons.Filled.Newspaper,
                        tr("الأخبار المختارة (${stories.size})",
                           "Selected stories (${stories.size})")) }
                    itemsIndexed(stories) { storyIdx, s ->
                        Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                            Column(Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(s.title, style = MaterialTheme.typography.titleMedium)
                                Text("${s.source} • ${s.category}" +
                                    if (s.publishedAt > 0) " • ${fmtTime(s.publishedAt)}" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                val why = editorReasons.getOrNull(storyIdx).orEmpty()
                                if (why.isNotBlank())
                                    Text(tr("ليه الخبر ده: $why", "Why this story: $why"),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.primary)
                                if (s.description.isNotBlank())
                                    Text(s.description.take(320),
                                        style = MaterialTheme.typography.bodyMedium)
                                if (s.link.isNotBlank()) TextButton(onClick = {
                                    ctx.startActivity(Intent(Intent.ACTION_VIEW,
                                        Uri.parse(s.link)))
                                }, Modifier.heightIn(min = 52.dp)
                                    .semantics { contentDescription = tr(
                                        "افتح الخبر الأصلي في المتصفح: ${s.title}",
                                        "Open the original story in the browser: ${s.title}") }) {
                                    Icon(Icons.Filled.OpenInNew, contentDescription = null)
                                    Text(tr("افتح الخبر الأصلي", "Open original story"))
                                }
                            }
                        }
                    }
                }
                if (chunks.isEmpty() && !busy) item {
                    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                        Column(Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Filled.Radio, contentDescription = null,
                                Modifier.size(56.dp),
                                tint = MaterialTheme.colorScheme.primary)
                            Text(tr("نشرة النهارده لسه متعملتش",
                                    "Today's briefing isn't made yet"),
                                style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.semantics { heading() })
                            Text(tr("دوس الزر اللي فوق، وهنقرأ لك أهم الأخبار بصوت إذاعي في دقايق. " +
                                    "أو افتح آخر الأخبار واختار خبر واحد تسمع ملخصه.",
                                    "Tap the button above and we'll read you the top stories in minutes. " +
                                    "Or open Latest news and pick one story to hear summarized."),
                                style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
                item { Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars)) }
            }
    }
}

@Composable
fun SectionTitle(icon: ImageVector, title: String, focusKey: Any? = null) {
    Row(verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(top = 6.dp)) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Text(title, style = MaterialTheme.typography.titleLarge,
            modifier = if (focusKey != null) Modifier.focusHeadingOnAppear(focusKey)
                       else Modifier.semantics { heading() })
    }
}

// ================= Onboarding =================

/**
 * First-run setup, in order: mode + interface language, news region,
 * provider key (or device voice), summary language/count, daily time.
 * Fully TalkBack-navigable; every step skippable, re-runnable in settings.
 */
@Composable
fun OnboardingScreen(settings: Settings, onDone: () -> Unit,
                     announce: (String) -> Unit, onUiChanged: () -> Unit = {}) {
    val ctx = LocalContext.current
    var step by remember { mutableIntStateOf(0) }
    var refresh by remember { mutableIntStateOf(0) }
    @Suppress("UNUSED_EXPRESSION") refresh
    fun bump() { refresh++; onUiChanged() }
    BackHandler(enabled = step > 0) { step-- }
    val steps = 5
    // Progress is announced in the UI language on every step change;
    // heading focus (below) lands after the transition.
    LaunchedEffect(step) {
        announce(tr("خطوة ${step + 1} من $steps", "Step ${step + 1} of $steps"))
    }
    Scaffold { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item { Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars)) }
            item {
                LinearProgressIndicator(progress = { (step + 1) / steps.toFloat() },
                    modifier = Modifier.fillMaxWidth()
                        .semantics {
                            contentDescription = tr("تقدم الإعداد", "Setup progress")
                            stateDescription = tr("خطوة ${step + 1} من $steps",
                                "Step ${step + 1} of $steps")
                        })
            }
            when (step) {
                0 -> item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(96.dp).clip(CircleShape)
                            .background(Brush.linearGradient(
                                listOf(Brand.Teal, Brand.TealBright))),
                            contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.Mic, contentDescription = null,
                                tint = Brand.Amber, modifier = Modifier.size(54.dp))
                        }
                        Text(tr("أهلاً بيك في صوت الأخبار 🎙", "Welcome to Sawt Al-Akhbar 🎙"),
                            style = MaterialTheme.typography.headlineLarge,
                            modifier = Modifier.focusHeadingOnAppear("onboard-$step"))
                        Text(tr("أخبار دولتك والعالم كل يوم، ملخصة ومتذاعة بصوت طبيعي — " +
                                "بأي لغة وأي خدمة تلخيص وصوت تختارها، وكل حاجة قابلة للتخصيص.",
                                "Your country's and the world's news every day, summarized and read " +
                                "aloud — in any language, with any summarizer and voice you choose."),
                            style = MaterialTheme.typography.bodyLarge)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(top = 16.dp)) {
                        ChoiceRow(tr("لغة الواجهة", "Interface language"), listOf(
                            "ar" to "العربية", "en" to "English",
                            "system" to tr("حسب الجهاز", "System")),
                            settings.uiLanguage, announce) {
                            settings.uiLanguage = it; bump()
                        }
                        ChoiceRow(tr("وضع الاستخدام", "Mode"), listOf(
                            "simple" to tr("بسيط: الأساسيات بهدوء", "Simple: calm essentials"),
                            "advanced" to tr("متقدم: كل الإعدادات", "Advanced: everything")),
                            settings.uiMode, announce) {
                            settings.uiMode = it; bump()
                        }
                        Text(tr("تقدر تبدّل الوضع واللغة في أي وقت من الإعدادات، من غير ما تخسر أي إعداد.",
                                "You can switch mode and language any time in Settings, losing nothing."),
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }
                1 -> item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SectionTitle(Icons.Filled.Public,
                            tr("دولة ولغة الأخبار", "News region & language"), focusKey = "onboard-$step")
                        Text(tr("الأخبار هتيجي من نسخة أخبار جوجل لدولتك، وتقدر تزود مصادر " +
                                "من كتالوج كبير أو روابطك الخاصة بعدين.",
                                "News comes from your region's Google News edition; add catalog " +
                                "or custom sources later."),
                            style = MaterialTheme.typography.bodyLarge)
                        var regionOpen by remember { mutableStateOf(false) }
                        PickerButton(tr("دولة الأخبار", "News region"),
                            Regions.byId(settings.regionId).displayName) { regionOpen = true }
                        if (regionOpen) PickerDialog(
                            tr("اختر دولة الأخبار", "Choose news region"),
                            Regions.all.map { it.id to it.displayName },
                            settings.regionId, announce,
                            onDismiss = { regionOpen = false }) { id ->
                            settings.regionId = id
                            val r = Regions.byId(id)
                            // Sensible summary-language default per region.
                            settings.dialect = when {
                                id == "eg" -> "egyptian"
                                r.lang == "en" -> "english"
                                r.lang == "ar" -> "msa"
                                else -> r.lang.let {
                                    mapOf("fr" to "french", "es" to "spanish",
                                        "de" to "german", "tr" to "turkish",
                                        "ur" to "urdu", "hi" to "hindi",
                                        "id" to "indonesian", "pt" to "portuguese")[it]
                                        ?: "msa"
                                }
                            }
                            bump()
                        }
                        MultiChoiceRow(tr("أقسام تهمك", "Categories you care about"),
                            Categories.all.map { it.id to it.displayName },
                            settings.categoryIds.toSet(), announce) { id, on ->
                            val cur = settings.categoryIds.toMutableList()
                            if (on && id !in cur) cur.add(id)
                            if (!on) cur.remove(id)
                            settings.categoryIds = cur.ifEmpty { listOf("top") }; bump()
                        }
                    }
                }
                2 -> item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SectionTitle(Icons.Filled.Key,
                            tr("مفتاح الخدمة أو صوت الجهاز", "Provider key or device voice"), focusKey = "onboard-$step")
                        Text(tr("أسهل بداية: مفتاح Gemini المجاني من Google للتلخيص والصوت معًا. " +
                                "بيتحفظ مشفّر على جهازك بس. أو استخدم صوت الجهاز من غير مفتاح، " +
                                "وهيقرا نص الأخبار زي ما هو لحد ما تضيف خدمة تلخيص.",
                                "Easiest start: a free Gemini key from Google for summary and voice. " +
                                "Stored encrypted on your device only. Or use the device voice with " +
                                "no key at all."),
                            style = MaterialTheme.typography.bodyLarge)
                        OutlinedButton(onClick = {
                            ctx.startActivity(Intent(Intent.ACTION_VIEW,
                                Uri.parse("https://aistudio.google.com/apikey")))
                        }, Modifier.fillMaxWidth().height(56.dp)
                            .semantics { contentDescription = tr(
                                "افتح Google AI Studio عشان تعمل مفتاح مجاني",
                                "Open Google AI Studio to create a free key") }) {
                            Icon(Icons.Filled.OpenInNew, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(tr("افتح Google AI Studio", "Open Google AI Studio"))
                        }
                        val keyState = rememberTextFieldState(settings.apiKey)
                        OutlinedSecureTextField(keyState,
                            label = { Text(tr("الصق مفتاح Gemini هنا", "Paste your Gemini key")) },
                            modifier = Modifier.fillMaxWidth())
                        Button(onClick = {
                            settings.apiKey = keyState.text.toString()
                            if (keyState.text.isNotBlank()) {
                                settings.summarizerProvider = "gemini"
                                settings.ttsProvider = "gemini"
                            }
                            bump()
                            announce(if (keyState.text.isNotBlank()) tr(
                                "اتحفظ المفتاح. كمّل الإعداد.",
                                "Key saved. Continue setup.")
                            else tr("لسه مفيش مفتاح. تقدر تكمل وتضيفه بعدين من الإعدادات.",
                                "No key yet. You can continue and add it later in Settings."))
                        }, Modifier.fillMaxWidth().height(56.dp)) {
                            Text(tr("احفظ المفتاح", "Save key"))
                        }
                        if (settings.apiKey.isNotBlank())
                            Text(tr("✓ المفتاح محفوظ", "✓ Key saved"),
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.titleMedium)
                        OutlinedButton(onClick = {
                            settings.ttsProvider = "android"; bump()
                            announce(tr("اخترت صوت الجهاز: هيشتغل من غير مفتاح. " +
                                "تقدر تضيف خدمة تلخيص بعدين من الإعدادات.",
                                "Device voice selected: it works with no key. " +
                                "You can add a summarizer later in Settings."))
                        }, Modifier.fillMaxWidth().height(56.dp)
                            .semantics { contentDescription = tr(
                                "استخدم صوت الجهاز المدمج من غير مفتاح",
                                "Use the built-in device voice with no key") }) {
                            Icon(Icons.Filled.PhoneAndroid, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(tr("استخدم صوت الجهاز (من غير مفتاح)",
                                    "Use device voice (no key)"))
                        }
                        Text(tr("وعندك خدمات تانية كتير في الإعدادات: OpenAI وOpenRouter وGroq " +
                                "وDeepSeek وClaude وOllama المحلي وElevenLabs وأي API مخصص.",
                                "Many more providers live in Settings: OpenAI, OpenRouter, Groq, " +
                                "DeepSeek, Claude, local Ollama, ElevenLabs, any custom API."),
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }
                3 -> item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SectionTitle(Icons.Filled.Tune,
                            tr("اختار نشرتك", "Shape your briefing"), focusKey = "onboard-$step")
                        ChoiceRow(tr("لغة ولهجة الملخص", "Summary language"),
                            ScriptPrompts.outputLanguages, settings.dialect, announce) {
                            settings.dialect = it; bump()
                        }
                        ChoiceRow(tr("عدد الأخبار", "Story count"),
                            listOf("5" to "5", "10" to "10", "15" to "15"),
                            settings.storyCount.toString(), announce) {
                            settings.storyCount = it.toInt(); bump()
                        }
                        Text(tr("إعدادات جاهزة:", "Ready-made setups:"),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.semantics { heading() })
                        OutlinedButton(onClick = {
                            settings.verboseSource = true; settings.verboseTime = true
                            settings.verbosePosition = true; settings.hapticsEnabled = true
                            settings.completionStyle = "full"; bump()
                            announce(tr("فعّلت إعداد قارئ الشاشة: وصف كامل وتأكيد صوتي واهتزاز",
                                "Screen reader setup on: full descriptions, spoken confirmation and haptics"))
                        }, Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .semantics { contentDescription = tr(
                                "فعّل إعداد قارئ الشاشة: وصف كامل لكل خبر",
                                "Turn on screen reader setup: full description for every story") }) {
                            Text(tr("♿ قارئ شاشة: وصف كامل",
                                "♿ Screen reader: full descriptions"))
                        }
                        OutlinedButton(onClick = {
                            settings.fontScale = 1.3f; settings.boldText = true
                            settings.largeTargets = true; settings.uiMode = "simple"; bump()
                            announce(tr("فعّلت إعداد كبار السن: خط كبير وعريض وأزرار كبيرة ووضع بسيط",
                                "Large-print setup on: big bold text, large buttons, Simple mode"))
                        }, Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .semantics { contentDescription = tr(
                                "فعّل إعداد كبار السن: خط وأزرار كبيرة",
                                "Turn on large-print setup: big text and buttons") }) {
                            Text(tr("👴 كبار السن: خط وأزرار كبيرة",
                                "👴 Large print: big text and buttons"))
                        }
                    }
                }
                else -> item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SectionTitle(Icons.Filled.Notifications,
                            tr("ميعاد النشرة اليومية", "Daily briefing time"), focusKey = "onboard-$step")
                        ChoiceRow(tr("الساعة", "Hour"),
                            (5..12).map { it.toString() to
                                tr("$it صباحًا", "$it AM") } +
                                listOf("18" to tr("6 مساءً", "6 PM"),
                                    "21" to tr("9 مساءً", "9 PM")),
                            settings.notifyHour.toString(), announce) {
                            settings.notifyHour = it.toInt()
                            Scheduler.schedule(ctx, settings); bump()
                        }
                        Text(tr("هنبعتلك تنبيه كل يوم حوالين الميعاد ده، فيه أزرار: اسمع، بعد ساعة، تخطي النهارده.",
                                "A daily notification around this time, with Listen, Snooze and Skip actions."),
                            style = MaterialTheme.typography.bodyLarge)
                        Text(tr("على شاومي وسامسونج، لو التنبيهات اتأخرت اسمح للتطبيق بالنشاط في الخلفية من إعدادات البطارية.",
                                "On Xiaomi/Samsung, allow background activity if notifications arrive late."),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (step > 0) OutlinedButton(onClick = { step-- },
                        Modifier.weight(1f).height(60.dp)) {
                        Text(tr("رجوع", "Back"))
                    }
                    Button(onClick = { if (step < steps - 1) step++ else onDone() },
                        Modifier.weight(2f).height(60.dp)
                            .semantics { contentDescription =
                                if (step < steps - 1) tr("الخطوة اللي بعدها", "Next step")
                                else tr("خلص الإعداد وابدأ", "Finish setup and start") }) {
                        Text(if (step < steps - 1) tr("اللي بعده", "Next")
                             else tr("يلا نبدأ 🎧", "Let's start 🎧"),
                            style = MaterialTheme.typography.titleLarge)
                    }
                }
                TextButton(onClick = onDone, Modifier.fillMaxWidth().heightIn(min = 52.dp)
                    .semantics { contentDescription =
                        tr("تخطي الإعداد دلوقتي", "Skip setup for now") }) {
                    Text(tr("تخطي دلوقتي — هظبط كل حاجة من الإعدادات",
                            "Skip for now — I'll set up in Settings"))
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
                  onOpen: (HistoryEntry) -> Unit, onChanged: () -> Unit,
                  announce: (String) -> Unit = {}) {
    val ctx = LocalContext.current
    var localRefresh by remember { mutableIntStateOf(0) }
    var confirmClear by remember { mutableStateOf(false) }
    val entries = remember(refreshKey, localRefresh) { HistoryStore.load(ctx) }
    BackHandler { onBack() }
    Scaffold(topBar = {
        TopAppBar(title = { Text(tr("سجل النشرات", "Briefing history"),
            Modifier.focusHeadingOnAppear("history")) }, navigationIcon = {
            IconButton(onClick = onBack, Modifier.size(56.dp)
                .semantics { contentDescription =
                    tr("رجوع للشاشة الرئيسية", "Back to Home") }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
            }
        }, actions = {
            if (entries.isNotEmpty()) IconButton(onClick = { confirmClear = true },
                Modifier.size(56.dp).semantics { contentDescription =
                    tr("امسح كل السجل", "Delete all history") }) {
                Icon(Icons.Filled.DeleteSweep, contentDescription = null)
            }
        })
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (confirmClear) item {
                Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Column(Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(tr("متأكد إنك عايز تمسح كل السجل؟",
                                "Delete the whole history?"),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.semantics { heading() })
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                HistoryStore.clear(ctx); localRefresh++; onChanged()
                                confirmClear = false
                                announce(tr("مسحنا كل سجل النشرات",
                                    "All briefing history deleted"))
                            }, Modifier.weight(1f).height(56.dp)
                                .semantics { contentDescription =
                                    tr("أيوه، امسح كل السجل", "Yes, delete all history") }) {
                                Text(tr("أيوه، امسح", "Yes, delete"))
                            }
                            OutlinedButton(onClick = { confirmClear = false },
                                Modifier.weight(1f).height(56.dp)) {
                                Text(tr("إلغاء", "Cancel"))
                            }
                        }
                    }
                }
            }
            if (entries.isEmpty()) item {
                Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Column(Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.History, contentDescription = null,
                            Modifier.size(52.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(tr("مفيش نشرات محفوظة لسه", "No saved briefings yet"),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.semantics { heading() })
                        Text(tr("أول نشرة تعملها هتتحفظ هنا عشان تسمعها تاني في أي وقت. " +
                            "الاحتفاظ الحالي: ${settings.retentionDays} يوم (من الإعدادات).",
                            "Your first briefing will be saved here to replay any time. " +
                            "Current retention: ${settings.retentionDays} days (in Settings)."),
                            style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            items(entries) { e ->
                Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Column(Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(fmtTime(e.createdAt),
                            style = MaterialTheme.typography.titleMedium)
                        Text(tr("${e.storyCount} خبر • ${e.chunks.size} جزء صوتي",
                            "${e.storyCount} stories • ${e.chunks.size} audio parts"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        e.stories.take(3).forEach {
                            Text("• ${it.title}",
                                style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { onOpen(e) }, Modifier.height(56.dp)
                                .semantics { contentDescription = tr(
                                    "افتح واسمع نشرة ${fmtTime(e.createdAt)}",
                                    "Open and listen to the briefing from ${fmtTime(e.createdAt)}") }) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text(tr("اسمعها", "Listen"))
                            }
                            OutlinedButton(onClick = {
                                HistoryStore.delete(ctx, e.id); localRefresh++; onChanged()
                                announce(tr("مسحنا نشرة ${fmtTime(e.createdAt)}",
                                    "Deleted the briefing from ${fmtTime(e.createdAt)}"))
                            }, Modifier.height(56.dp)
                                .semantics { contentDescription = tr(
                                    "امسح نشرة ${fmtTime(e.createdAt)}",
                                    "Delete the briefing from ${fmtTime(e.createdAt)}") }) {
                                Icon(Icons.Filled.Delete, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text(tr("امسح", "Delete"))
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars)) }
        }
    }
}
