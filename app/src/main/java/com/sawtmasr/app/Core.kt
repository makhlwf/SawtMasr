package com.sawtmasr.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.preferences.SharedPreferencesMigration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

data class Story(
    val title: String, val description: String, val link: String,
    val source: String, val category: String, val publishedAt: Long, // epoch ms, 0 = unknown
    val imageUrl: String = ""
)

data class FeedSource(val id: String, val name: String, val category: String, val url: String, val defaultOn: Boolean)

object Sources {
    val presets = listOf(
        FeedSource("masrawy_egypt", "مصراوي — أخبار مصر", "مصر", "https://www.masrawy.com/rss/feed/35", true),
        FeedSource("masrawy_economy", "مصراوي — اقتصاد", "اقتصاد", "https://www.masrawy.com/rss/feed/206", true),
        FeedSource("youm7_breaking", "اليوم السابع — أخبار عاجلة", "عاجل", "https://www.youm7.com/rss/SectionRss?SectionID=319", true),
        FeedSource("almasry", "المصري اليوم — أخبار", "مصر", "https://www.almasryalyoum.com/rss/rssfeeds", false),
        FeedSource("aljazeera", "الجزيرة نت — العالم", "العالم", "https://www.aljazeera.net/aljazeerarss/a7c186be-1baa-4bd4-9d80-a84db769f779/73d0e1b4-532f-45ef-b135-bfdff8b8cab9", false),
        FeedSource("masrawy_world", "مصراوي — عرب وعالم", "العالم", "https://www.masrawy.com/rss/feed/202", false),
        FeedSource("gnews_egypt", "أخبار جوجل — مصر", "مصر", "https://news.google.com/rss?hl=ar&gl=EG&ceid=EG:ar", false),
        FeedSource("gnews_sports", "أخبار جوجل — رياضة مصر", "رياضة", "https://news.google.com/rss/headlines/section/topic/SPORTS?hl=ar&gl=EG&ceid=EG:ar", false),
        FeedSource("gnews_business", "أخبار جوجل — اقتصاد مصر", "اقتصاد", "https://news.google.com/rss/headlines/section/topic/BUSINESS?hl=ar&gl=EG&ceid=EG:ar", false)
    )
    val voices = listOf("Zephyr","Puck","Charon","Kore","Fenrir","Leda","Orus","Aoede","Callirrhoe","Autonoe",
        "Enceladus","Iapetus","Umbriel","Algieba","Despina","Erinome","Algenib","Rasalgethi","Laomedeia",
        "Achernar","Alnilam","Schedar","Gacrux","Pulcherrima","Achird","Zubenelgenubi","Vindemiatrix",
        "Sadachbia","Sadaltager","Sulafat")
}

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "settings_ds",
    produceMigrations = { ctx -> listOf(SharedPreferencesMigration(ctx, "settings")) }
)

/**
 * API key storage: AES-256-GCM with a non-exportable Android Keystore key
 * (the current recommended approach; androidx.security:security-crypto /
 * EncryptedSharedPreferences was deprecated in Apr 2025, final release 1.1.0).
 * Ciphertext+IV live in a private prefs file; the key never leaves the Keystore,
 * is never logged, and is only sent to Google. A one-shot migration reads any
 * legacy EncryptedSharedPreferences value so existing users keep their key.
 */
object SecureKey {
    private const val ALIAS = "sawtmasr_gemini_key"
    @Volatile private var available: Boolean? = null

    private fun key(): javax.crypto.SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build())
        return gen.generateKey()
    }

    fun isAvailable(): Boolean = available ?: try { key(); true } catch (e: Exception) { false }
        .also { available = it }

    fun get(context: Context): String {
        val prefs = context.getSharedPreferences("secure_v2", Context.MODE_PRIVATE)
        val iv = prefs.getString("iv", null); val ct = prefs.getString("ct", null)
        if (iv != null && ct != null) {
            return try {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key(),
                    GCMParameterSpec(128, Base64.decode(iv, Base64.DEFAULT)))
                String(cipher.doFinal(Base64.decode(ct, Base64.DEFAULT)), Charsets.UTF_8)
            } catch (e: Exception) { "" }
        }
        // One-shot legacy migration (deprecated EncryptedSharedPreferences).
        val legacyFile = File(context.applicationInfo.dataDir, "shared_prefs/secure.xml")
        if (legacyFile.exists()) {
            try {
                @Suppress("DEPRECATION")
                val master = androidx.security.crypto.MasterKey.Builder(context)
                    .setKeyScheme(androidx.security.crypto.MasterKey.KeyScheme.AES256_GCM).build()
                @Suppress("DEPRECATION")
                val legacy = androidx.security.crypto.EncryptedSharedPreferences.create(
                    context, "secure", master,
                    androidx.security.crypto.EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    androidx.security.crypto.EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
                val old = legacy.getString("gemini_key", "") ?: ""
                if (old.isNotBlank()) {
                    put(context, old)
                    legacy.edit().clear().apply()
                    return old
                }
            } catch (e: Exception) { /* legacy unreadable; user re-enters key */ }
        }
        return ""
    }

    fun put(context: Context, value: String) {
        val prefs = context.getSharedPreferences("secure_v2", Context.MODE_PRIVATE)
        if (value.isBlank()) { prefs.edit().clear().apply(); return }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val ct = cipher.doFinal(value.trim().toByteArray(Charsets.UTF_8))
        prefs.edit()
            .putString("iv", Base64.encodeToString(cipher.iv, Base64.DEFAULT))
            .putString("ct", Base64.encodeToString(ct, Base64.DEFAULT))
            .apply()
    }
}

/**
 * Settings backed by Jetpack DataStore (Preferences), migrated automatically
 * from the old SharedPreferences file. A process-wide in-memory cache keeps the
 * simple synchronous property API; writes go through DataStore transactions.
 */
class Settings(private val context: Context) {
    companion object {
        @Volatile private var cache: MutableMap<String, Any?>? = null
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
    private val map: MutableMap<String, Any?> get() {
        cache?.let { return it }
        val loaded: MutableMap<String, Any?> = runBlocking {
            context.settingsDataStore.data.first().asMap()
                .entries.associate { it.key.name to it.value as Any? }.toMutableMap()
        }
        cache = loaded
        return loaded
    }

    var apiKey: String
        get() = try { SecureKey.get(context) } catch (e: Exception) { "" }
        set(v) { try { SecureKey.put(context, v) } catch (e: Exception) { /* surfaced via secureAvailable */ } }
    val secureAvailable get() = SecureKey.isAvailable()

    private fun s(k: String, d: String) = map[k] as? String ?: d
    private fun put(k: String, v: String) { map[k] = v
        scope.launch { context.settingsDataStore.edit { it[stringPreferencesKey(k)] = v } } }
    private fun b(k: String, d: Boolean) = map[k] as? Boolean ?: d
    private fun putB(k: String, v: Boolean) { map[k] = v
        scope.launch { context.settingsDataStore.edit { it[booleanPreferencesKey(k)] = v } } }
    private fun i(k: String, d: Int) = (map[k] as? Number)?.toInt() ?: d
    private fun putI(k: String, v: Int) { map[k] = v
        scope.launch { context.settingsDataStore.edit { it[intPreferencesKey(k)] = v } } }

    /** "system" (default) | "light" | "dark" */
    var themeMode: String get() = s("themeMode", "system"); set(v) = put("themeMode", v)
    var dialect: String get() = s("dialect", "egyptian"); set(v) = put("dialect", v)
    var tone: String get() = s("tone", "calm presenter"); set(v) = put("tone", v)
    var storyCount: Int get() = i("storyCount", 10); set(v) = putI("storyCount", v)
    var summarizerModel: String get() = s("sumModel", "gemini-3.1-flash-lite"); set(v) = put("sumModel", v)
    var ttsModel: String get() = s("ttsModel", "gemini-3.8-flash-lite-tts"); set(v) = put("ttsModel", v)
    var voice: String get() = s("voice", "Charon"); set(v) = put("voice", v)
    var style: String get() = s("style", "Read like a calm Egyptian radio news presenter, clear and warm."); set(v) = put("style", v)
    var speed: Float
        get() = (map["speed"] as? Number)?.toFloat() ?: 1.0f
        set(v) { map["speed"] = v
            scope.launch { context.settingsDataStore.edit { it[floatPreferencesKey("speed")] = v } } }
    var notifyHour: Int get() = i("notifyHour", 8); set(v) = putI("notifyHour", v)
    var notifyMinute: Int get() = i("notifyMinute", 0); set(v) = putI("notifyMinute", v)
    var dailyEnabled: Boolean get() = b("daily", true); set(v) = putB("daily", v)
    var customRss: String get() = s("customRss", ""); set(v) = put("customRss", v)
    var onboarded: Boolean get() = b("onboarded", false); set(v) = putB("onboarded", v)
    var extractArticles: Boolean get() = b("extract", true); set(v) = putB("extract", v)
    var followKeywords: String get() = s("followKw", ""); set(v) = put("followKw", v)
    var blockKeywords: String get() = s("blockKw", ""); set(v) = put("blockKw", v)
    var governorate: String get() = s("governorate", ""); set(v) = put("governorate", v)
    var retentionDays: Int get() = i("retentionDays", 14); set(v) = putI("retentionDays", v)
    var activeProfile: String get() = s("activeProfile", "morning"); set(v) = put("activeProfile", v)
    var customProfilesJson: String get() = s("customProfiles", "[]"); set(v) = put("customProfiles", v)
    // Rough usage accounting (estimates, shown in Settings).
    var usageBriefings: Int get() = i("usageBriefings", 0); set(v) = putI("usageBriefings", v)
    var usageInputTokens: Int get() = i("usageInTok", 0); set(v) = putI("usageInTok", v)
    var usageOutputTokens: Int get() = i("usageOutTok", 0); set(v) = putI("usageOutTok", v)
    var usageAudioSeconds: Int get() = i("usageAudioSec", 0); set(v) = putI("usageAudioSec", v)
    var lastUsageNote: String get() = s("lastUsage", ""); set(v) = put("lastUsage", v)
    var autoUpdate: Boolean get() = b("autoUpdate", true); set(v) = putB("autoUpdate", v)
    var lastUpdateCheck: Long
        get() = (map["lastUpdateCheck"] as? Number)?.toLong() ?: 0L
        set(v) { map["lastUpdateCheck"] = v
            scope.launch { context.settingsDataStore.edit { it[longPreferencesKey("lastUpdateCheck")] = v } } }
    var lastNotifiedUpdate: Int get() = i("lastNotifiedUpdate", 0); set(v) = putI("lastNotifiedUpdate", v)
    fun sourceHealth(id: String): String = s("health_$id", "")
    fun setSourceHealth(id: String, v: String) = put("health_$id", v)
    fun sourceOn(src: FeedSource) = b("src_${src.id}", src.defaultOn)
    fun setSourceOn(src: FeedSource, on: Boolean) = putB("src_${src.id}", on)
}

/** Tolerant RSS/Atom parsing for messy Egyptian feeds. Pure Kotlin/JVM so it is unit-testable. */
object FeedParser {
    fun repair(raw: String): String {
        var t = raw.removePrefix("\uFEFF")
        // strip invalid XML control chars and replacement chars
        t = t.filter { c -> c == '\n' || c == '\r' || c == '\t' || c.code >= 0x20 }
        t = t.replace("\uFFFD", "")
        // fix common undeclared HTML entities outside CDATA (simple global pass is fine for feeds)
        val entities = mapOf("&nbsp;" to " ", "&mdash;" to "—", "&ndash;" to "–", "&hellip;" to "…",
            "&laquo;" to "«", "&raquo;" to "»", "&rsquo;" to "’", "&lsquo;" to "‘",
            "&rdquo;" to "”", "&ldquo;" to "“", "&copy;" to "©")
        for ((k, v) in entities) t = t.replace(k, v)
        // bare ampersands not starting a valid entity
        t = t.replace(Regex("&(?!(amp|lt|gt|quot|apos|#[0-9]+|#x[0-9a-fA-F]+);)"), "&amp;")
        return t
    }

    private fun tag(block: String, vararg names: String): String {
        for (n in names) {
            val m = Regex("(?is)<$n(?:\\s[^>]*)?>(.*?)</$n>").find(block)
            if (m != null) return cleanText(m.groupValues[1])
            val self = Regex("(?is)<$n[^>]*href\\s*=\\s*\"([^\"]+)\"").find(block)
            if (self != null && n == "link") return self.groupValues[1].trim()
        }
        return ""
    }

    fun cleanText(s: String): String {
        var t = s.replace(Regex("(?is)<!\\[CDATA\\[(.*?)\\]\\]>")) { it.groupValues[1] }
        t = t.replace(Regex("(?is)<[^>]+>"), " ")
        t = decodeEntities(t)
        t = t.replace("\uFFFD", "")
        t = t.replace(Regex("\\s+"), " ").trim()
        // boilerplate
        t = t.replace(Regex("(?i)[،,.\\s]*(للتفاصيل من هنا|التفاصيل من هنا|اقرأ المزيد|للمزيد من التفاصيل)\\s*\\.?\\s*$"), "").trim()
        t = t.replace(Regex("\\.\\.\\.$"), "…")
        return t
    }

    fun decodeEntities(s: String): String {
        var t = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
            .replace("&apos;", "'").replace("&#39;", "'").replace("&nbsp;", " ")
        t = Regex("&#(\\d+);").replace(t) { m -> m.groupValues[1].toIntOrNull()?.let { String(Character.toChars(it)) } ?: "" }
        t = Regex("&#x([0-9a-fA-F]+);").replace(t) { m -> m.groupValues[1].toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: "" }
        return t.replace("&amp;", "&")
    }

    fun canonicalUrl(url: String): String {
        var u = decodeEntities(url.trim())
        val q = u.indexOf('?')
        if (q >= 0) {
            val base = u.substring(0, q)
            val kept = u.substring(q + 1).split('&').filter { p ->
                val k = p.substringBefore('=').lowercase()
                !k.startsWith("utm_") && k !in setOf("traffic_source", "fbclid", "gclid", "ref", "output")
            }
            u = if (kept.isEmpty()) base else base + "?" + kept.joinToString("&")
        }
        return u
    }

    fun parse(raw: String, source: String, category: String): List<Story> {
        val xml = repair(raw)
        val blocks = Regex("(?is)<item(?:\\s[^>]*)?>(.*?)</item>").findAll(xml).map { it.groupValues[1] }.toList()
            .ifEmpty { Regex("(?is)<entry(?:\\s[^>]*)?>(.*?)</entry>").findAll(xml).map { it.groupValues[1] }.toList() }
        return blocks.mapNotNull { b ->
            val title = tag(b, "title")
            if (title.isBlank()) return@mapNotNull null
            val desc = tag(b, "description", "summary", "content:encoded", "content")
            val link = canonicalUrl(tag(b, "link", "guid"))
            val dateStr = tag(b, "pubDate", "published", "updated", "dc:date", "date")
            val img = Regex("(?is)<(?:media:thumbnail|media:content|enclosure)[^>]*url\\s*=\\s*\"([^\"]+)\"")
                .find(b)?.groupValues?.get(1)?.let { decodeEntities(it) } ?: ""
            Story(title, desc.take(600), link, source, category, parseDate(dateStr), img)
        }
    }

    private val cairo: TimeZone = TimeZone.getTimeZone("Africa/Cairo")
    private val arabicMonths = mapOf("يناير" to 0, "فبراير" to 1, "مارس" to 2, "أبريل" to 3, "ابريل" to 3,
        "مايو" to 4, "يونيو" to 5, "يوليو" to 6, "أغسطس" to 7, "اغسطس" to 7, "سبتمبر" to 8,
        "أكتوبر" to 9, "اكتوبر" to 9, "نوفمبر" to 10, "ديسمبر" to 11)

    fun parseDate(s0: String): Long {
        val s = s0.trim(); if (s.isEmpty()) return 0
        // Arabic: الأربعاء، 23 ديسمبر 2026 10:12 م
        val ar = Regex("(\\d{1,2})\\s+(\\S+)\\s+(\\d{4})(?:\\s+(\\d{1,2}):(\\d{2})\\s*([صم])?)?").find(s)
        if (ar != null && arabicMonths.containsKey(ar.groupValues[2])) {
            var hour = ar.groupValues[4].toIntOrNull() ?: 0
            val min = ar.groupValues[5].toIntOrNull() ?: 0
            when (ar.groupValues[6]) { "م" -> if (hour < 12) hour += 12; "ص" -> if (hour == 12) hour = 0 }
            val cal = Calendar.getInstance(cairo)
            cal.set(ar.groupValues[3].toInt(), arabicMonths[ar.groupValues[2]]!!,
                ar.groupValues[1].toInt(), hour, min, 0); cal.set(Calendar.MILLISECOND, 0)
            return cal.timeInMillis
        }
        val patterns = listOf(
            "EEE, dd MMM yyyy HH:mm:ss Z" to null,          // RFC-822 with tz
            "EEE, dd MMM yyyy HH:mm:ss zzz" to null,
            "yyyy-MM-dd'T'HH:mm:ssXXX" to null,             // ISO
            "yyyy-MM-dd'T'HH:mm:ss'Z'" to TimeZone.getTimeZone("UTC"),
            "MM/dd/yyyy h:mm:ss a" to cairo,                // Masrawy US format, no tz
            "MM/dd/yyyy HH:mm:ss" to cairo,
            "yyyy-MM-dd HH:mm:ss" to cairo
        )
        for ((p, tz) in patterns) {
            try {
                val f = SimpleDateFormat(p, Locale.US); f.isLenient = false
                if (tz != null) f.timeZone = tz
                return f.parse(s)?.time ?: continue
            } catch (e: Exception) { /* try next */ }
        }
        return 0
    }
}

object Dedupe {
    fun normalize(title: String): String {
        var t = title.lowercase()
        t = t.replace(Regex("[\u064B-\u0652\u0640]"), "") // diacritics + tatweel
        t = t.replace('ة', 'ه').replace('ى', 'ي').replace('إ', 'ا').replace('أ', 'ا').replace('آ', 'ا')
        t = t.replace(Regex("[٠-٩]")) { (it.value[0].code - 0x660).toString() }
        t = t.replace(Regex("[^\\p{L}\\p{N} ]"), " ")
        return t.replace(Regex("\\s+"), " ").trim()
    }
    private fun tokens(t: String) = normalize(t).split(' ').filter { it.length > 2 }.toSet()
    fun similar(a: String, b: String): Boolean {
        val ta = tokens(a); val tb = tokens(b)
        if (ta.isEmpty() || tb.isEmpty()) return false
        val inter = ta.intersect(tb).size.toDouble()
        val jaccard = inter / ta.union(tb).size
        val containment = inter / minOf(ta.size, tb.size)
        return jaccard >= 0.55 || containment >= 0.8
    }
    /** Keep first occurrence (caller sorts by source priority/freshness). Cap repeated topic words. */
    fun dedupe(stories: List<Story>, perTopicCap: Int = 2): List<Story> {
        val kept = mutableListOf<Story>()
        val topicCounts = mutableMapOf<String, Int>()
        for (s in stories) {
            if (kept.any { similar(it.title, s.title) || (it.link.isNotEmpty() && it.link == s.link) }) continue
            val topic = tokens(s.title).firstOrNull { it.length > 3 } ?: ""
            val c = topicCounts.getOrDefault(topic, 0)
            if (topic.isNotEmpty() && c >= perTopicCap && kept.size >= 4) continue
            topicCounts[topic] = c + 1
            kept.add(s)
        }
        return kept
    }
}
