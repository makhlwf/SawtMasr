package com.sawtmasr.app

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** One installed device voice, flattened for pure selection logic + UI. */
data class DeviceVoiceInfo(
    val name: String, val localeTag: String, val language: String,
    val networkRequired: Boolean, val quality: Int = 0
) {
    /** Pick-list label in the UI language, TalkBack-friendly. */
    val label: String get() = name + " — " + if (networkRequired)
        tr("يحتاج إنترنت", "needs internet") else tr("يعمل بدون إنترنت", "works offline")
}

/**
 * Pure device-voice logic (unit-tested): offline-first voice selection,
 * locale fallback order, error-code naming/messaging, text splitting.
 *
 * Error codes (android.speech.tts.TextToSpeech): -4 ERROR_SERVICE,
 * -6 ERROR_NETWORK, -7 ERROR_NETWORK_TIMEOUT, -9 ERROR_NOT_INSTALLED_YET.
 * Makhlwf's log showed -7 then -4: the Arabic voice on his phone is a
 * network voice (or its data is not downloaded), so synthesis timed out
 * reaching the network, then the service errored.
 */
object DeviceVoiceLogic {

    fun errorName(code: Int): String = when (code) {
        -1 -> "ERROR"
        -3 -> "ERROR_SYNTHESIS"
        -4 -> "ERROR_SERVICE"
        -5 -> "ERROR_OUTPUT"
        -6 -> "ERROR_NETWORK"
        -7 -> "ERROR_NETWORK_TIMEOUT"
        -8 -> "ERROR_INVALID_REQUEST"
        -9 -> "ERROR_NOT_INSTALLED_YET"
        else -> "ERROR_$code"
    }

    fun isRetryable(code: Int): Boolean = code in setOf(-4, -6, -7, -9, -3)

    /** Human, actionable message in the UI language; raw code stays in logs. */
    fun errorMessage(code: Int, networkRequired: Boolean, languageNameAr: String,
                     languageNameEn: String): String = when (code) {
        -7, -6 -> tr(
            "صوت الجهاز للغة $languageNameAr يحتاج إنترنت والشبكة مردتش في الوقت المناسب. " +
                "اتأكد من الاتصال، أو حمّل صوت $languageNameAr بدون إنترنت من إعدادات الموبايل: " +
                "إمكانية الوصول، تحويل النص إلى كلام، تثبيت البيانات الصوتية. " +
                "أو اختر خدمة صوت تانية من إعدادات التطبيق.",
            "The device voice for $languageNameEn needs the internet and the network did not answer in time. " +
                "Check the connection, or download the offline $languageNameEn voice from the phone settings: " +
                "Accessibility, Text-to-speech, Install voice data. " +
                "Or choose another voice provider in the app settings.")
        -9 -> tr(
            "بيانات صوت $languageNameAr لسه بتتحمّل على الموبايل ومش جاهزة. " +
                "استنى لما التحميل يخلص من إعدادات الموبايل: إمكانية الوصول، تحويل النص إلى كلام، " +
                "أو اختر خدمة صوت تانية من إعدادات التطبيق.",
            "The $languageNameEn voice data is still downloading on the phone and is not ready yet. " +
                "Wait for the download to finish in the phone settings: Accessibility, Text-to-speech, " +
                "or choose another voice provider in the app settings.")
        -4 -> tr(
            "خدمة صوت الجهاز وقعت وهي بتجهز الصوت" +
                (if (networkRequired) "، والصوت المختار يحتاج إنترنت" else "") +
                ". جرّب تاني، أو حمّل صوت $languageNameAr بدون إنترنت من إعدادات الموبايل: " +
                "إمكانية الوصول، تحويل النص إلى كلام، أو اختر خدمة صوت تانية من إعدادات التطبيق.",
            "The device voice service failed while preparing the audio" +
                (if (networkRequired) ", and the selected voice needs the internet" else "") +
                ". Try again, or download the offline $languageNameEn voice from the phone settings: " +
                "Accessibility, Text-to-speech, or choose another voice provider in the app settings.")
        else -> tr(
            "صوت الجهاز فشل وهو بيجهز الصوت. جرّب تاني، أو حمّل صوت $languageNameAr " +
                "من إعدادات الموبايل: إمكانية الوصول، تحويل النص إلى كلام، " +
                "أو اختر خدمة صوت تانية من إعدادات التطبيق.",
            "The device voice failed while preparing the audio. Try again, or download the " +
                "$languageNameEn voice from the phone settings: Accessibility, Text-to-speech, " +
                "or choose another voice provider in the app settings.")
    }

    /**
     * Voice selection: an explicitly chosen voice wins (even if it needs
     * the network — failure is then handled gracefully); otherwise prefer
     * installed OFFLINE voices for the locale, exact locale before
     * language-only, higher quality first. [offlineOnly] for the retry.
     */
    fun pick(voices: List<DeviceVoiceInfo>, explicitName: String,
             localeTag: String, language: String,
             offlineOnly: Boolean = false): DeviceVoiceInfo? {
        if (explicitName.isNotBlank() && !offlineOnly)
            voices.firstOrNull { it.name == explicitName }?.let { return it }
        val pool = voices.filter { it.language == language &&
            (!offlineOnly || !it.networkRequired) }
        fun score(v: DeviceVoiceInfo): Int = when {
            v.localeTag.equals(localeTag, ignoreCase = true) && !v.networkRequired -> 0
            !v.networkRequired -> 1
            v.localeTag.equals(localeTag, ignoreCase = true) -> 2
            else -> 3
        }
        return pool.sortedWith(compareBy<DeviceVoiceInfo> { score(it) }
            .thenByDescending { it.quality }.thenBy { it.name }).firstOrNull()
    }

    /** ar-EG -> ar -> engine default (""). */
    fun localeChain(localeTag: String): List<String> {
        val lang = localeTag.substringBefore('-').substringBefore('_')
        return listOf(localeTag, lang, "").distinct()
    }

    /** Sentence-aware split under the engine's max input length. */
    fun splitText(text: String, maxChars: Int): List<String> {
        val clean = text.trim()
        if (clean.isEmpty()) return emptyList()
        val max = if (maxChars in 100..100_000) maxChars else 3500
        if (clean.length <= max) return listOf(clean)
        val sentences = Regex("(?<=[.!?؟…\\n])\\s+").split(clean)
            .map { it.trim() }.filter { it.isNotEmpty() }
        val parts = mutableListOf<String>()
        var cur = StringBuilder()
        fun flush() { if (cur.isNotEmpty()) { parts.add(cur.toString()); cur = StringBuilder() } }
        for (s in sentences) {
            if (s.length > max) {
                flush()
                var rest = s
                while (rest.length > max) {
                    val cut = rest.lastIndexOf(' ', max).takeIf { it > max / 2 } ?: max
                    parts.add(rest.substring(0, cut).trim())
                    rest = rest.substring(cut).trim()
                }
                if (rest.isNotEmpty()) cur.append(rest)
            } else if (cur.length + s.length + 1 > max) {
                flush(); cur.append(s)
            } else {
                if (cur.isNotEmpty()) cur.append(' ')
                cur.append(s)
            }
        }
        flush()
        return parts.filter { it.isNotBlank() }
    }

    /**
     * Concatenate WAV files (same format) into one: keep the first
     * header, append the PCM data of the rest, fix RIFF/data sizes.
     * Returns null if any part is not a parseable WAV.
     */
    fun concatWav(parts: List<ByteArray>): ByteArray? {
        if (parts.isEmpty()) return null
        if (parts.size == 1) return parts[0]
        fun dataRange(b: ByteArray): IntRange? {
            if (b.size < 44) return null
            if (String(b.copyOfRange(0, 4)) != "RIFF" ||
                String(b.copyOfRange(8, 12)) != "WAVE") return null
            var i = 12
            while (i + 8 <= b.size) {
                val id = String(b.copyOfRange(i, i + 4))
                val size = (b[i + 4].toInt() and 0xFF) or
                    ((b[i + 5].toInt() and 0xFF) shl 8) or
                    ((b[i + 6].toInt() and 0xFF) shl 16) or
                    ((b[i + 7].toInt() and 0xFF) shl 24)
                if (id == "data") {
                    val start = i + 8
                    val end = minOf(b.size, start + size)
                    return start until end
                }
                i += 8 + size + (size % 2)
            }
            return null
        }
        val ranges = parts.map { dataRange(it) ?: return null }
        val header = parts[0].copyOfRange(0, ranges[0].first)
        val totalData = ranges.sumOf { it.last - it.first + 1 }
        val out = ByteArray(header.size + totalData)
        System.arraycopy(header, 0, out, 0, header.size)
        var pos = header.size
        for ((idx, r) in ranges.withIndex()) {
            val len = r.last - r.first + 1
            System.arraycopy(parts[idx], r.first, out, pos, len)
            pos += len
        }
        fun put32(off: Int, v: Int) {
            out[off] = (v and 0xFF).toByte(); out[off + 1] = ((v shr 8) and 0xFF).toByte()
            out[off + 2] = ((v shr 16) and 0xFF).toByte(); out[off + 3] = ((v shr 24) and 0xFF).toByte()
        }
        put32(4, out.size - 8)
        put32(header.size - 4, totalData)
        return out
    }
}

/**
 * Android built-in TTS as a no-key provider, integrated into the same
 * audio-file pipeline as every other provider. v2.0.2 robustness:
 * offline voices preferred, language-data checked up front, text split
 * under the engine limit, ONE engine instance reused across chunks
 * (serialized by a mutex — create/shutdown per chunk raced the bound
 * service), and on ERROR_SERVICE / ERROR_NETWORK_TIMEOUT one retry with
 * a fresh engine + offline voice + locale fallback (ar-EG -> ar ->
 * engine default) before giving up to the provider fallback chain.
 */
object AndroidTts {

    private val mutex = Mutex()
    private var engine: TextToSpeech? = null
    private var engineReady = false

    fun localeFor(dialect: String, region: Region): Locale = when {
        dialect == "english" || region.lang == "en" -> Locale.forLanguageTag(region.hl)
        dialect == "egyptian" -> Locale.forLanguageTag("ar-EG")
        dialect in listOf("french", "spanish", "german", "turkish",
            "urdu", "hindi", "indonesian", "portuguese") ->
            Locale.forLanguageTag(when (dialect) {
                "french" -> "fr"; "spanish" -> "es"; "german" -> "de"
                "turkish" -> "tr"; "urdu" -> "ur"; "hindi" -> "hi"
                "indonesian" -> "id"; else -> "pt" })
        else -> Locale.forLanguageTag("ar")
    }

    private fun shutdownEngine() {
        try { engine?.stop(); engine?.shutdown() } catch (e: Exception) { }
        engine = null; engineReady = false
    }

    /** Create (once) and await engine init. Caller holds [mutex]. */
    private suspend fun ensureEngine(context: Context): TextToSpeech {
        engine?.let { if (engineReady) return it }
        shutdownEngine()
        val created = withTimeoutOrNull(30_000) {
            suspendCancellableCoroutine<TextToSpeech?> { cont ->
                var tts: TextToSpeech? = null
                tts = TextToSpeech(context.applicationContext) { status ->
                    if (cont.isActive) cont.resume(
                        if (status == TextToSpeech.SUCCESS) tts else null)
                }
                cont.invokeOnCancellation {
                    try { tts?.shutdown() } catch (e: Exception) { }
                }
            }
        }
        if (created == null) {
            shutdownEngine()
            throw ApiException(tr(
                "محرك صوت الجهاز معرفش يشتغل. اتأكد إن فيه محرك تحويل نص لكلام مفعّل في إعدادات الموبايل: إمكانية الوصول، تحويل النص إلى كلام.",
                "The device voice engine could not start. Make sure a text-to-speech engine is enabled in the phone settings: Accessibility, Text-to-speech."))
        }
        engine = created; engineReady = true
        return created
    }

    private fun voiceInfos(tts: TextToSpeech): List<DeviceVoiceInfo> = try {
        tts.voices.orEmpty().map {
            DeviceVoiceInfo(it.name, it.locale.toLanguageTag(),
                it.locale.language, it.isNetworkConnectionRequired, it.quality)
        }
    } catch (e: Exception) { emptyList() }

    private class SynthFailure(val code: Int, val networkRequired: Boolean,
                               val voiceName: String, val localeTag: String) :
        Exception("device-tts $code")

    /** One synthesis attempt on the shared engine. Caller holds [mutex]. */
    private suspend fun attempt(
        context: Context, text: String, outFile: File, locale: Locale,
        explicitVoice: String, speed: Float, offlineOnly: Boolean,
        localeTagOverride: String?
    ) {
        val tts = ensureEngine(context)
        val engineName = try { tts.defaultEngine ?: "?" } catch (e: Exception) { "?" }
        // Locale fallback chain: requested -> language -> engine default.
        val chain = if (localeTagOverride != null)
            DeviceVoiceLogic.localeChain(localeTagOverride)
        else DeviceVoiceLogic.localeChain(locale.toLanguageTag())
        var chosenLocale: Locale? = null
        var langResult = TextToSpeech.LANG_NOT_SUPPORTED
        for (tag in chain) {
            val loc = if (tag.isEmpty()) null else Locale.forLanguageTag(tag)
            val r = try {
                if (loc == null) TextToSpeech.LANG_AVAILABLE else tts.setLanguage(loc)
            } catch (e: Exception) { TextToSpeech.LANG_NOT_SUPPORTED }
            if (r != TextToSpeech.LANG_MISSING_DATA &&
                r != TextToSpeech.LANG_NOT_SUPPORTED) {
                chosenLocale = loc; langResult = r; break
            }
            langResult = r
        }
        val infos = voiceInfos(tts)
        val picked = DeviceVoiceLogic.pick(infos, explicitVoice,
            (chosenLocale ?: locale).toLanguageTag(), locale.language, offlineOnly)
        if (chosenLocale == null && picked == null) {
            ErrorLog.log(context, "Device TTS: engine=$engineName locale=${locale.toLanguageTag()} " +
                "langResult=$langResult voices=${infos.size} textLen=${text.length} result=LANG_UNAVAILABLE")
            throw ApiException(tr(
                "صوت الجهاز معندوش لغة ${locale.getDisplayLanguage(Locale("ar"))} محمّلة. " +
                    "حمّلها من إعدادات الموبايل: إمكانية الوصول، تحويل النص إلى كلام، تثبيت البيانات الصوتية، " +
                    "أو اختر خدمة صوت تانية من إعدادات التطبيق.",
                "The device voice does not have the ${locale.getDisplayLanguage(Locale.ENGLISH)} language downloaded. " +
                    "Download it from the phone settings: Accessibility, Text-to-speech, Install voice data, " +
                    "or choose another voice provider in the app settings."))
        }
        var networkRequired = false
        var voiceName = ""
        if (picked != null) {
            val v: Voice? = try {
                tts.voices?.firstOrNull { it.name == picked.name }
            } catch (e: Exception) { null }
            if (v != null) {
                try { tts.voice = v } catch (e: Exception) { }
                networkRequired = picked.networkRequired
                voiceName = picked.name
            }
        }
        try { tts.setSpeechRate(speed.coerceIn(0.5f, 2.0f)) } catch (e: Exception) { }
        val maxLen = try { TextToSpeech.getMaxSpeechInputLength() }
            catch (e: Exception) { 3500 }
        val parts = DeviceVoiceLogic.splitText(text, maxLen)
        ErrorLog.log(context, "Device TTS: engine=$engineName voice=${voiceName.ifBlank { "default" }} " +
            "locale=${(chosenLocale ?: locale).toLanguageTag()} network=$networkRequired " +
            "offlineOnly=$offlineOnly textLen=${text.length} parts=${parts.size}")
        val partFiles = mutableListOf<File>()
        try {
            for ((idx, part) in parts.withIndex()) {
                val pf = if (parts.size == 1) outFile
                    else File(outFile.parentFile, outFile.name + ".part$idx.wav")
                pf.parentFile?.mkdirs()
                if (pf.exists()) pf.delete()
                synthOne(tts, part, pf, networkRequired, voiceName,
                    (chosenLocale ?: locale).toLanguageTag())
                partFiles.add(pf)
            }
            if (parts.size > 1) {
                val bytes = partFiles.map { it.readBytes() }
                val combined = DeviceVoiceLogic.concatWav(bytes)
                    ?: throw SynthFailure(TextToSpeech.ERROR_OUTPUT,
                        networkRequired, voiceName, locale.toLanguageTag())
                outFile.writeBytes(combined)
                partFiles.forEach { try { it.delete() } catch (e: Exception) { } }
            }
        } catch (e: Exception) {
            partFiles.forEach { try { it.delete() } catch (x: Exception) { } }
            throw e
        }
        if (!outFile.exists() || outFile.length() <= 44)
            throw SynthFailure(TextToSpeech.ERROR_OUTPUT, networkRequired,
                voiceName, locale.toLanguageTag())
    }

    private suspend fun synthOne(tts: TextToSpeech, text: String, file: File,
                                 networkRequired: Boolean, voiceName: String,
                                 localeTag: String) {
        val id = "sawtakhbar_${System.nanoTime()}"
        val ok = withTimeoutOrNull(90_000) {
            suspendCancellableCoroutine<Boolean> { cont ->
                tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(uid: String?) { }
                    override fun onDone(uid: String?) {
                        if (uid == id && cont.isActive) cont.resume(true)
                    }
                    @Deprecated("deprecated in API 21")
                    override fun onError(uid: String?) {
                        if (uid == id && cont.isActive) cont.resumeWithException(
                            SynthFailure(TextToSpeech.ERROR, networkRequired, voiceName, localeTag))
                    }
                    override fun onError(uid: String?, code: Int) {
                        if (uid == id && cont.isActive) cont.resumeWithException(
                            SynthFailure(code, networkRequired, voiceName, localeTag))
                    }
                })
                val rc = try {
                    tts.synthesizeToFile(text, Bundle(), file, id)
                } catch (e: Exception) { TextToSpeech.ERROR }
                if (rc != TextToSpeech.SUCCESS && cont.isActive)
                    cont.resumeWithException(SynthFailure(
                        TextToSpeech.ERROR_INVALID_REQUEST, networkRequired, voiceName, localeTag))
                cont.invokeOnCancellation { try { tts.stop() } catch (e: Exception) { } }
            }
        }
        if (ok != true) throw SynthFailure(TextToSpeech.ERROR_NETWORK_TIMEOUT,
            networkRequired, voiceName, localeTag)
    }

    /**
     * Synthesize [text] into [outFile] (WAV). [voiceName] blank = automatic
     * (offline-first). On a retryable service/network failure, retries once
     * with a fresh engine, an offline voice and the locale fallback chain,
     * then throws a human actionable ApiException (code only in the log).
     */
    suspend fun synthesizeToFile(
        context: Context, text: String, outFile: File,
        dialect: String, region: Region, voiceName: String, speed: Float
    ) {
        val clean = FeedParser.cleanText(text)
        val locale = localeFor(dialect, region)
        mutex.withLock {
            try {
                withContext(Dispatchers.Main) {
                    attempt(context, clean, outFile, locale, voiceName, speed,
                        offlineOnly = false, localeTagOverride = null)
                }
            } catch (e: SynthFailure) {
                ErrorLog.log(context, "Device TTS failed: code=${e.code} " +
                    "(${DeviceVoiceLogic.errorName(e.code)}) voice=${e.voiceName.ifBlank { "default" }} " +
                    "locale=${e.localeTag} network=${e.networkRequired} textLen=${clean.length}")
                if (!DeviceVoiceLogic.isRetryable(e.code)) throw humanError(e, locale)
                // Retry once: fresh engine, offline voice, locale fallback.
                shutdownEngine()
                try {
                    withContext(Dispatchers.Main) {
                        attempt(context, clean, outFile, locale, voiceName, speed,
                            offlineOnly = true,
                            localeTagOverride = locale.language)
                    }
                    ErrorLog.log(context, "Device TTS retry succeeded with offline voice/locale fallback")
                } catch (e2: SynthFailure) {
                    ErrorLog.log(context, "Device TTS retry failed: code=${e2.code} " +
                        "(${DeviceVoiceLogic.errorName(e2.code)}) voice=${e2.voiceName.ifBlank { "default" }} " +
                        "locale=${e2.localeTag} network=${e2.networkRequired} textLen=${clean.length}")
                    shutdownEngine()
                    throw humanError(e2, locale)
                }
            }
        }
    }

    private fun humanError(e: SynthFailure, locale: Locale): ApiException =
        ApiException(DeviceVoiceLogic.errorMessage(e.code, e.networkRequired,
            locale.getDisplayLanguage(Locale("ar")),
            locale.getDisplayLanguage(Locale.ENGLISH)))

    /** Installed voices for the locale, offline first (settings pick-list). */
    suspend fun voices(context: Context, dialect: String,
                       region: Region): List<DeviceVoiceInfo> {
        val locale = localeFor(dialect, region)
        return mutex.withLock {
            try {
                withContext(Dispatchers.Main) {
                    val tts = ensureEngine(context)
                    voiceInfos(tts)
                        .filter { it.language == locale.language }
                        .sortedWith(compareBy<DeviceVoiceInfo> { it.networkRequired }
                            .thenByDescending { it.quality }.thenBy { it.name })
                }
            } catch (e: Exception) { emptyList() }
        }
    }

    /** Back-compat name list. */
    suspend fun voiceNames(context: Context, dialect: String,
                           region: Region): List<String> =
        voices(context, dialect, region).map { it.name }

    /**
     * Real-path device-voice test for Diagnostics: synthesizes a short
     * sentence through synthesizeToFile and reports pass/fail specifically.
     */
    suspend fun testVoice(context: Context, dialect: String, region: Region,
                          voiceName: String, speed: Float): String {
        // Spoken sample follows the summary language, not the UI language.
        val sample = if (localeFor(dialect, region).language == "ar")
            tr("ده اختبار لصوت الجهاز في صوت الأخبار.", "ده اختبار لصوت الجهاز في صوت الأخبار.")
        else "This is a device voice test in Sawt Al-Akhbar."
        val tmp = File(context.cacheDir, "device_tts_test.wav")
        synthesizeToFile(context, sample, tmp, dialect, region, voiceName, speed)
        val size = tmp.length()
        try { tmp.delete() } catch (e: Exception) { }
        return tr("صوت الجهاز شغال: جهّز ملف صوت تجريبي ($size بايت) بنجاح.",
            "The device voice works: it prepared a test audio file ($size bytes) successfully.")
    }
}
