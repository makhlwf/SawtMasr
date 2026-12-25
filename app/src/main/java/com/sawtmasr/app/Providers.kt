package com.sawtmasr.app

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * v2.0.0 generalization layer: regions/languages, Google News editions,
 * summarizer providers (Gemini + OpenAI-compatible family + Anthropic via its
 * OpenAI-compatible endpoint) and TTS providers (Gemini, OpenAI-compatible
 * /audio/speech, ElevenLabs, Android built-in). Request builders, response
 * parsers, URL building and error mapping are pure functions so they are
 * unit-testable with fixture JSON and no real keys.
 */

// ---------- Regions & categories ----------

data class Region(
    val id: String, val nameAr: String, val hl: String, val gl: String,
    val ceidLang: String, val lang: String, val timeZone: String,
    val nameEn: String = ""
) {
    /** Region name in the current UI language. */
    val displayName: String get() = tr(nameAr, nameEn.ifBlank { nameAr })
}

object Regions {
    val all = listOf(
        Region("eg", "مصر", "ar", "EG", "ar", "ar", "Africa/Cairo", nameEn = "Egypt"),
        Region("ly", "ليبيا", "ar", "LY", "ar", "ar", "Africa/Tripoli", nameEn = "Libya"),
        Region("sa", "السعودية", "ar", "SA", "ar", "ar", "Asia/Riyadh", nameEn = "Saudi Arabia"),
        Region("ae", "الإمارات", "ar", "AE", "ar", "ar", "Asia/Dubai", nameEn = "United Arab Emirates"),
        Region("qa", "قطر", "ar", "QA", "ar", "ar", "Asia/Qatar", nameEn = "Qatar"),
        Region("kw", "الكويت", "ar", "KW", "ar", "ar", "Asia/Kuwait", nameEn = "Kuwait"),
        Region("om", "عُمان", "ar", "OM", "ar", "ar", "Asia/Muscat", nameEn = "Oman"),
        Region("bh", "البحرين", "ar", "BH", "ar", "ar", "Asia/Bahrain", nameEn = "Bahrain"),
        Region("jo", "الأردن", "ar", "JO", "ar", "ar", "Asia/Amman", nameEn = "Jordan"),
        Region("ps", "فلسطين", "ar", "PS", "ar", "ar", "Asia/Gaza", nameEn = "Palestine"),
        Region("lb", "لبنان", "ar", "LB", "ar", "ar", "Asia/Beirut", nameEn = "Lebanon"),
        Region("sy", "سوريا", "ar", "SY", "ar", "ar", "Asia/Damascus", nameEn = "Syria"),
        Region("iq", "العراق", "ar", "IQ", "ar", "ar", "Asia/Baghdad", nameEn = "Iraq"),
        Region("ye", "اليمن", "ar", "YE", "ar", "ar", "Asia/Aden", nameEn = "Yemen"),
        Region("sd", "السودان", "ar", "SD", "ar", "ar", "Africa/Khartoum", nameEn = "Sudan"),
        Region("ma", "المغرب", "ar", "MA", "ar", "ar", "Africa/Casablanca", nameEn = "Morocco"),
        Region("dz", "الجزائر", "ar", "DZ", "ar", "ar", "Africa/Algiers", nameEn = "Algeria"),
        Region("tn", "تونس", "ar", "TN", "ar", "ar", "Africa/Tunis", nameEn = "Tunisia"),
        Region("mr", "موريتانيا", "ar", "MR", "ar", "ar", "Africa/Nouakchott", nameEn = "Mauritania"),
        Region("so", "الصومال", "so", "SO", "so", "so", "Africa/Mogadishu", nameEn = "Somalia"),
        Region("dj", "جيبوتي", "fr", "DJ", "fr", "fr", "Africa/Djibouti", nameEn = "Djibouti"),
        Region("km", "جزر القمر", "fr", "KM", "fr", "fr", "Indian/Comoro", nameEn = "Comoros"),
        Region("global_ar", "عالمي بالعربية", "ar", "US", "ar", "ar", "UTC", nameEn = "Global (Arabic)"),
        Region("us_en", "أمريكا (English)", "en-US", "US", "en", "en", "America/New_York", nameEn = "United States (English)"),
        Region("gb_en", "بريطانيا (English)", "en-GB", "GB", "en", "en", "Europe/London", nameEn = "United Kingdom (English)"),
        Region("ca_en", "كندا (English)", "en-CA", "CA", "en", "en", "America/Toronto", nameEn = "Canada (English)"),
        Region("au_en", "أستراليا (English)", "en-AU", "AU", "en", "en", "Australia/Sydney", nameEn = "Australia (English)"),
        Region("in_en", "الهند (English)", "en-IN", "IN", "en", "en", "Asia/Kolkata", nameEn = "India (English)"),
        Region("global_en", "عالمي (English)", "en", "US", "en", "en", "UTC", nameEn = "Global (English)"),
        Region("fr_fr", "فرنسا (Français)", "fr", "FR", "fr", "fr", "Europe/Paris", nameEn = "France (Français)"),
        Region("es_es", "إسبانيا (Español)", "es", "ES", "es", "es", "Europe/Madrid", nameEn = "Spain (Español)"),
        Region("es_mx", "المكسيك (Español)", "es-419", "MX", "es-419", "es", "America/Mexico_City", nameEn = "Mexico (Español)"),
        Region("de_de", "ألمانيا (Deutsch)", "de", "DE", "de", "de", "Europe/Berlin", nameEn = "Germany (Deutsch)"),
        Region("tr_tr", "تركيا (Türkçe)", "tr", "TR", "tr", "tr", "Europe/Istanbul", nameEn = "Turkey (Türkçe)"),
        Region("ur_pk", "باكستان (اردو)", "ur", "PK", "ur", "ur", "Asia/Karachi", nameEn = "Pakistan (اردو)"),
        Region("hi_in", "الهند (हिन्दी)", "hi", "IN", "hi", "hi", "Asia/Kolkata", nameEn = "India (हिन्दी)"),
        Region("id_id", "إندونيسيا (Bahasa)", "id", "ID", "id", "id", "Asia/Jakarta", nameEn = "Indonesia (Bahasa)"),
        Region("pt_br", "البرازيل (Português)", "pt-BR", "BR", "pt-419", "pt", "America/Sao_Paulo", nameEn = "Brazil (Português)"),
        Region("pt_pt", "البرتغال (Português)", "pt-PT", "PT", "pt-150", "pt", "Europe/Lisbon", nameEn = "Portugal (Português)")
    )
    fun byId(id: String): Region = all.firstOrNull { it.id == id } ?: all.first()
}

data class NewsCategory(val id: String, val nameAr: String, val topic: String?,
                        val nameEn: String = "") {
    /** Category name in the current UI language. */
    val displayName: String get() = tr(nameAr, nameEn.ifBlank { nameAr })
}

object Categories {
    val all = listOf(
        NewsCategory("top", "الأهم", null, nameEn = "Top stories"),
        NewsCategory("world", "العالم", "WORLD", nameEn = "World"),
        NewsCategory("nation", "المحلي", "NATION", nameEn = "Local"),
        NewsCategory("business", "اقتصاد", "BUSINESS", nameEn = "Business"),
        NewsCategory("technology", "تكنولوجيا", "TECHNOLOGY", nameEn = "Technology"),
        NewsCategory("sports", "رياضة", "SPORTS", nameEn = "Sport"),
        NewsCategory("entertainment", "ترفيه", "ENTERTAINMENT", nameEn = "Entertainment"),
        NewsCategory("science", "علوم", "SCIENCE", nameEn = "Science"),
        NewsCategory("health", "صحة", "HEALTH", nameEn = "Health")
    )
    fun byId(id: String): NewsCategory = all.firstOrNull { it.id == id } ?: all.first()
}

object GoogleNews {
    /** Pure URL builder for a Google News RSS edition + optional topic. */
    fun url(region: Region, category: NewsCategory): String {
        val q = "hl=${region.hl}&gl=${region.gl}&ceid=${region.gl}:${region.ceidLang}"
        return if (category.topic == null) "https://news.google.com/rss?$q"
        else "https://news.google.com/rss/headlines/section/topic/${category.topic}?$q"
    }

    fun feed(region: Region, category: NewsCategory): FeedSource = FeedSource(
        id = "gnews_${region.id}_${category.id}",
        name = tr("أخبار جوجل — ${region.nameAr} — ${category.nameAr}",
                  "Google News — ${region.displayName} — ${category.displayName}"),
        category = category.displayName,
        url = url(region, category),
        defaultOn = true
    )
}

// ---------- Custom RSS list ----------

data class CustomFeed(val id: String, val name: String, val url: String, val on: Boolean)

object CustomFeeds {
    fun parse(json: String, legacySingleUrl: String): List<CustomFeed> {
        val out = mutableListOf<CustomFeed>()
        try {
            val arr = JSONArray(json)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val url = o.optString("url").trim()
                if (url.isBlank()) continue
                out.add(CustomFeed(
                    o.optString("id").ifBlank { "custom_$i" },
                    o.optString("name").ifBlank { hostName(url) },
                    url, o.optBoolean("on", true)))
            }
        } catch (e: Exception) { /* fall through to legacy */ }
        // One-shot migration: the old single custom RSS URL becomes list item 1.
        if (out.isEmpty() && legacySingleUrl.isNotBlank())
            out.add(CustomFeed("custom_legacy", hostName(legacySingleUrl.trim()),
                legacySingleUrl.trim(), true))
        return out
    }

    fun serialize(feeds: List<CustomFeed>): String {
        val arr = JSONArray()
        feeds.forEach { f -> arr.put(JSONObject().put("id", f.id).put("name", f.name)
            .put("url", f.url).put("on", f.on)) }
        return arr.toString()
    }

    fun hostName(url: String): String {
        val host = url.substringAfter("://").substringBefore("/").substringBefore(":")
            .removePrefix("www.")
        return if (host.isBlank()) tr("مصدر مخصص", "Custom source")
            else tr("مصدر مخصص — $host", "Custom source — $host")
    }
}

/** Which feeds a fetch (briefing / latest / daily worker) actually uses. */
object NewsFeeds {
    /**
     * Catalog sources relevant to a region (settings shows these; a
     * "show whole catalog" toggle reveals the rest): Egypt sources only for
     * Egypt, Arabic catalog for Arabic regions, English catalog for English
     * regions, both for other languages (Google News carries those).
     */
    /**
     * Sources shown for a region: that country's own sources first-class,
     * plus general sources in the region's language (Arabic general for
     * Arabic regions, English/world for the rest). The full catalog is
     * one toggle away in Settings; enabled sources are always fetched
     * even if their country is not the selected region.
     */
    fun visiblePresets(regionId: String): List<FeedSource> {
        val region = Regions.byId(regionId)
        return Sources.presets.filter { src ->
            when {
                src.feedCountry.isNotBlank() ->
                    src.feedCountry.equals(region.gl, ignoreCase = true)
                src.group == "ar" -> region.lang == "ar"
                src.group == "en" -> region.lang != "ar"
                src.feedLang.isNotBlank() -> src.feedLang == region.lang
                else -> true
            }
        }
    }

    fun enabledFeeds(settings: Settings): List<FeedSource> {
        val region = Regions.byId(settings.regionId)
        val feeds = mutableListOf<FeedSource>()
        if (settings.googleNewsEnabled) {
            settings.categoryIds.forEach { catId ->
                feeds.add(GoogleNews.feed(region, Categories.byId(catId)))
            }
        }
        feeds += Sources.presets.filter { settings.sourceOn(it) }
        feeds += settings.customFeeds.filter { it.on }.map {
            FeedSource(it.id, it.name, tr("مخصص", "Custom"),
                UrlTemplates.resolve(it.url, region, it.name), true)
        }
        return feeds
    }
}

// ---------- Migration defaults (pure, unit-tested) ----------

/**
 * Existing installs (already onboarded before v2.0.0) keep Egypt + Egyptian
 * dialect + curated sources exactly as before; new installs get the general
 * defaults and choose region/language in onboarding.
 */
object MigrationDefaults {
    fun regionId(onboarded: Boolean, stored: String?): String =
        stored?.takeIf { it.isNotBlank() } ?: "eg"
    fun dialect(onboarded: Boolean, stored: String?): String =
        stored?.takeIf { it.isNotBlank() } ?: if (onboarded) "egyptian" else "msa"
    fun googleNewsEnabled(onboarded: Boolean, stored: Boolean?): Boolean =
        stored ?: !onboarded
    fun style(onboarded: Boolean, stored: String?): String =
        stored?.takeIf { it.isNotBlank() } ?: if (onboarded)
            "Read like a calm Egyptian radio news presenter, clear and warm."
        else "Read like a calm radio news presenter, clear and warm."
}

// ---------- Provider presets & config ----------

data class SummarizerPreset(
    val id: String, val nameAr: String, val defaultBaseUrl: String,
    val defaultModel: String, val keyOptional: Boolean = false,
    val hintAr: String = "", val nameEn: String = "", val hintEn: String = ""
) {
    /** Provider name in the current UI language. */
    val displayName: String get() = tr(nameAr, nameEn.ifBlank { nameAr })
    /** Setup hint in the current UI language. */
    val hint: String get() = tr(hintAr, hintEn.ifBlank { hintAr })
}

object SummarizerPresets {
    val all = listOf(
        SummarizerPreset("gemini", "Gemini (Google)", "", "gemini-3.1-flash-lite",
            hintAr = "المفتاح المجاني من Google AI Studio.",
            nameEn = "Gemini (Google)", hintEn = "The free key comes from Google AI Studio."),
        SummarizerPreset("openai", "OpenAI", "https://api.openai.com/v1", "gpt-4o-mini",
            nameEn = "OpenAI"),
        SummarizerPreset("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "openai/gpt-4o-mini",
            hintAr = "بوابة واحدة لمئات النماذج؛ اسم النموذج بصيغة provider/model.",
            nameEn = "OpenRouter",
            hintEn = "One gateway to hundreds of models; model names use the provider/model form."),
        SummarizerPreset("groq", "Groq", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile",
            nameEn = "Groq"),
        SummarizerPreset("deepseek", "DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat",
            nameEn = "DeepSeek"),
        SummarizerPreset("together", "Together AI", "https://api.together.xyz/v1",
            "meta-llama/Llama-3.3-70B-Instruct-Turbo", nameEn = "Together AI"),
        SummarizerPreset("mistral", "Mistral", "https://api.mistral.ai/v1", "mistral-small-latest",
            nameEn = "Mistral"),
        SummarizerPreset("anthropic", "Anthropic (Claude)", "https://api.anthropic.com/v1",
            "claude-sonnet-4-5",
            hintAr = "بيشتغل من نقطة التوافق مع OpenAI بتاعة Anthropic.",
            nameEn = "Anthropic (Claude)",
            hintEn = "Works through Anthropic's OpenAI-compatible endpoint."),
        SummarizerPreset("ollama", "Ollama (محلي)", "http://localhost:11434/v1", "llama3.1",
            keyOptional = true,
            hintAr = "سيرفر محلي من غير مفتاح. على الموبايل localhost يعني الموبايل نفسه؛ " +
                "لو Ollama على كمبيوتر، حط عنوان IP بتاعه على الشبكة بدل localhost.",
            nameEn = "Ollama (local)",
            hintEn = "A local server with no key. On the phone, localhost means the phone itself; " +
                "if Ollama runs on a computer, enter that computer's network IP address instead of localhost."),
        SummarizerPreset("lmstudio", "LM Studio (محلي)", "http://localhost:1234/v1", "",
            keyOptional = true,
            hintAr = "سيرفر محلي من غير مفتاح. سيب اسم النموذج فاضي أو اجلب النماذج عشان تختار المحمّل.",
            nameEn = "LM Studio (local)",
            hintEn = "A local server with no key. Leave the model name blank, or fetch the models to pick the loaded one."),
        SummarizerPreset("custom", "مخصص (OpenAI-compatible)", "", "",
            hintAr = "أي API متوافق مع OpenAI: حط عنوان الأساس (base URL) والمفتاح واسم النموذج.",
            nameEn = "Custom (OpenAI-compatible)",
            hintEn = "Any OpenAI-compatible API: enter the base URL, the key, and the model name.")
    )
    fun byId(id: String): SummarizerPreset = all.firstOrNull { it.id == id } ?: all.first()
}

data class TtsPreset(
    val id: String, val nameAr: String, val defaultBaseUrl: String,
    val defaultModel: String, val defaultVoice: String,
    val presetVoices: List<String> = emptyList(), val keyOptional: Boolean = false,
    val hintAr: String = "", val nameEn: String = "", val hintEn: String = ""
) {
    /** Provider name in the current UI language. */
    val displayName: String get() = tr(nameAr, nameEn.ifBlank { nameAr })
    /** Setup hint in the current UI language. */
    val hint: String get() = tr(hintAr, hintEn.ifBlank { hintAr })
}

object TtsPresets {
    val openAiVoices = listOf("alloy", "ash", "ballad", "coral", "echo", "fable",
        "nova", "onyx", "sage", "shimmer", "verse", "marin", "cedar")
    val all = listOf(
        TtsPreset("gemini", "Gemini (Google)", "", "gemini-3.8-flash-lite-tts", "Charon",
            presetVoices = Sources.voices,
            hintAr = "أصوات Gemini وأسلوب القراءة زي ما هي.",
            nameEn = "Gemini (Google)", hintEn = "Gemini voices and reading style, as before."),
        TtsPreset("openai", "OpenAI", "https://api.openai.com/v1", "gpt-4o-mini-tts", "coral",
            presetVoices = openAiVoices, nameEn = "OpenAI"),
        TtsPreset("custom", "مخصص (OpenAI-compatible)", "", "tts-1", "alloy",
            presetVoices = openAiVoices,
            hintAr = "أي خدمة صوت متوافقة مع OpenAI عندها ‎/audio/speech‎.",
            nameEn = "Custom (OpenAI-compatible)",
            hintEn = "Any OpenAI-compatible voice service with an /audio/speech endpoint."),
        TtsPreset("elevenlabs", "ElevenLabs", "https://api.elevenlabs.io/v1",
            "eleven_multilingual_v2", "",
            hintAr = "محتاج مفتاح ElevenLabs ومعرّف الصوت (Voice ID) من حسابك.",
            nameEn = "ElevenLabs",
            hintEn = "Needs an ElevenLabs key and the Voice ID from your account."),
        TtsPreset("android", "صوت الجهاز (Android)", "", "", "",
            keyOptional = true,
            hintAr = "محرك الصوت المدمج في الموبايل — من غير مفتاح وبيشتغل من غير نت لو الصوت محمّل. " +
                "الجودة على حسب أصوات جهازك.",
            nameEn = "Device voice (Android)",
            hintEn = "The phone's built-in voice engine — no key, and it works offline if the voice is downloaded. " +
                "Quality depends on your device's voices.")
    )
    fun byId(id: String): TtsPreset = all.firstOrNull { it.id == id } ?: all.first()
}

/** Resolved config for the selected summarizer / TTS provider. */
data class ProviderConfig(
    val presetId: String, val nameAr: String, val baseUrl: String,
    val apiKey: String, val model: String, val voice: String = "",
    val extraHeaders: String = "", val instructions: String = "",
    val keyOptional: Boolean = false,
    // Advanced escape hatches (self-fixable when an API changes):
    val endpointPath: String = "", val authHeader: String = "Authorization",
    val authPrefix: String = "Bearer ", val extraBody: String = "",
    val temperature: Double = 0.4, val topP: Double = -1.0, val maxTokens: Int = 0,
    val timeoutSec: Int = 90, val retryCount: Int = 0, val ttsFormat: String = "mp3",
    val nameEn: String = ""
) {
    /** Provider name in the current UI language. */
    val displayName: String get() = tr(nameAr, nameEn.ifBlank { nameAr })
    val isLocal: Boolean get() {
        val h = baseUrl.substringAfter("://").substringBefore("/").substringBefore(":").lowercase()
        return h == "localhost" || h == "127.0.0.1" || h == "10.0.2.2" ||
            h.startsWith("192.168.") || h.startsWith("10.") ||
            Regex("^172\\.(1[6-9]|2\\d|3[01])\\.").containsMatchIn(h)
    }
    /** Ready to call: endpoint + model (+ key unless local/optional). */
    fun ready(kind: String): Boolean = when {
        presetId == "gemini" -> apiKey.isNotBlank()
        presetId == "android" -> true
        baseUrl.isBlank() -> false
        kind == "tts" && presetId == "elevenlabs" -> apiKey.isNotBlank() && voice.isNotBlank()
        model.isBlank() && !(presetId == "lmstudio") -> false
        !keyOptional && apiKey.isBlank() -> false
        else -> true
    }
    /**
     * What's missing before this provider can be called, in the current UI
     * language (name kept for existing callers). Empty when ready.
     */
    fun missingAr(kind: String): String = when {
        presetId == "gemini" -> tr("محتاج مفتاح Gemini في الإعدادات",
            "A Gemini API key is needed in Settings")
        presetId == "android" -> ""
        baseUrl.isBlank() -> tr("محتاج عنوان الأساس (base URL) لخدمة $displayName في الإعدادات",
            "A base URL for $displayName is needed in Settings")
        kind == "tts" && presetId == "elevenlabs" && voice.isBlank() -> tr(
            "محتاج معرّف صوت ElevenLabs (Voice ID) في الإعدادات",
            "An ElevenLabs Voice ID is needed in Settings")
        model.isBlank() && presetId != "lmstudio" -> tr(
            "محتاج اسم نموذج لخدمة $displayName في الإعدادات",
            "A model name for $displayName is needed in Settings")
        apiKey.isBlank() -> tr("محتاج مفتاح API لخدمة $displayName في الإعدادات",
            "An API key for $displayName is needed in Settings")
        else -> ""
    }
    /** Localized alias for [missingAr]. */
    fun missing(kind: String): String = missingAr(kind)
}

// ---------- Shared prompt building ----------

object ScriptPrompts {
    /** Summary/output language + dialect choices (independent of news/UI language). */
    /** Labels follow the UI language; language names stay in their own language. */
    val outputLanguages: List<Pair<String, String>> get() = listOf(
        "msa" to tr("فصحى (عام)", "Modern Standard Arabic (general)"),
        "egyptian" to tr("عامية مصرية", "Egyptian Arabic dialect"), "english" to "English",
        "french" to "Français", "spanish" to "Español", "german" to "Deutsch",
        "turkish" to "Türkçe", "urdu" to "اردو", "hindi" to "हिन्दी",
        "indonesian" to "Bahasa Indonesia", "portuguese" to "Português")

    fun dialectText(dialect: String): String = when (dialect) {
        "egyptian" -> "Egyptian Arabic dialect (العامية المصرية)"
        "english" -> "clear broadcast English"
        "french" -> "clear broadcast French"
        "spanish" -> "clear broadcast Spanish"
        "german" -> "clear broadcast German"
        "turkish" -> "clear broadcast Turkish"
        "urdu" -> "clear broadcast Urdu"
        "hindi" -> "clear broadcast Hindi"
        "indonesian" -> "clear broadcast Indonesian"
        "portuguese" -> "clear broadcast Portuguese"
        else -> "Modern Standard Arabic (الفصحى), plain and general, not tied to one country"
    }

    fun lengthText(length: String): String = when (length) {
        "short" -> "1-2 very short sentences per story"
        "long" -> "4-5 sentences per story with the key details"
        else -> "2-3 sentences per story"
    }

    fun briefing(stories: List<Story>, dialect: String, tone: String,
                 length: String = "medium", greeting: String = "", signOff: String = ""): String {
        val items = stories.mapIndexed { idx, s ->
            "${idx + 1}. [${s.source} | ${s.category}] ${s.title}\n${s.description}"
        }.joinToString("\n\n")
        return """
You are the script writer for "Sawt Al-Akhbar" (صوت الأخبار), a daily news radio briefing.
Write a spoken bulletin script in ${dialectText(dialect)}, tone: $tone.
Rules:
- Use ONLY facts present in the items below. Never invent details, numbers, or quotes.
- Name the source naturally for each story.
- Write numbers, dates and currency the way they should be pronounced.
- Short, clear spoken sentences. ${lengthText(length)}.
${if (greeting.isNotBlank()) "- Start the intro with exactly: \"$greeting\"" else ""}
${if (signOff.isNotBlank()) "- End the outro with exactly: \"$signOff\"" else ""}
- Return ONLY valid JSON, no markdown, in this exact shape:
{"intro":"...","stories":[{"index":1,"spoken":"..."}],"outro":"..."}
- "index" must match the item number each spoken story is based on. Include every item exactly once, in the given order.

Items:
$items
""".trimIndent()
    }

    fun one(story: Story, dialect: String, tone: String, length: String = "medium"): String {
        val sentences = when (length) {
            "short" -> "2-3 short sentences"
            "long" -> "7-10 sentences with all key details"
            else -> "4-6 short, clear spoken sentences"
        }
        return """
You are the script writer for "Sawt Al-Akhbar" (صوت الأخبار), a news radio app.
Write a spoken summary of the single news item below, in ${dialectText(dialect)}, tone: $tone.
Rules:
- Use ONLY facts present in the item. Never invent details, numbers, or quotes.
- Start by naming the source naturally.
- $sentences: what happened, the key details, and why it matters if the item says so.
- Write numbers, dates and currency the way they should be pronounced.
- Return ONLY valid JSON, no markdown, in this exact shape:
{"spoken":"..."}

Item:
[${story.source} | ${story.category}] ${story.title}
${story.description}
""".trimIndent()
    }
}

// ---------- OpenAI-compatible wire format (pure builders/parsers) ----------

object OpenAiWire {
    fun normalizeBase(baseUrl: String): String = baseUrl.trim().trimEnd('/')

    /** Extra headers: one "Name: value" per line, or a JSON object. Pure. */
    fun parseExtraHeaders(raw: String): Map<String, String> {
        val t = raw.trim(); if (t.isEmpty()) return emptyMap()
        if (t.startsWith("{")) {
            return try {
                val o = JSONObject(t); val out = linkedMapOf<String, String>()
                val keys = o.keys()
                while (keys.hasNext()) { val k = keys.next(); out[k] = o.optString(k) }
                out
            } catch (e: Exception) { emptyMap() }
        }
        return t.lines().mapNotNull { line ->
            val i = line.indexOf(':')
            if (i <= 0) null else line.substring(0, i).trim() to line.substring(i + 1).trim()
        }.filter { it.first.isNotEmpty() }.toMap()
    }

    fun chatRequestBody(model: String, prompt: String, temperature: Double = 0.4,
                        topP: Double = -1.0, maxTokens: Int = 0): JSONObject {
        val body = JSONObject()
            .put("model", model)
            .put("messages", JSONArray().put(JSONObject()
                .put("role", "user").put("content", prompt)))
            .put("temperature", temperature)
        if (topP >= 0) body.put("top_p", topP)
        if (maxTokens > 0) body.put("max_tokens", maxTokens)
        return body
    }

    /** Extract assistant text from a chat-completions response. Pure. */
    fun parseChatText(resp: JSONObject): String {
        val msg = resp.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")
            ?: throw ApiException(tr("الخدمة رجعت رد من غير محتوى. جرّب نموذج تاني.",
                "The provider returned a response with no content. Try another model."))
        val content = msg.opt("content")
        val text = when (content) {
            is String -> content
            is JSONArray -> (0 until content.length()).joinToString("") { i ->
                content.optJSONObject(i)?.optString("text") ?: ""
            }
            else -> ""
        }
        if (text.isBlank()) throw ApiException(tr("الخدمة رجعت ملخص فاضي. جرّب نموذج تاني.",
            "The provider returned an empty summary. Try another model."))
        return text
    }

    /** Model ids from a /models response, sorted. Pure. */
    fun parseModels(resp: JSONObject): List<String> {
        val data = resp.optJSONArray("data") ?: return emptyList()
        return (0 until data.length()).mapNotNull { i ->
            data.optJSONObject(i)?.optString("id")?.takeIf { it.isNotBlank() }
        }.distinct().sorted()
    }

    fun speechRequestBody(model: String, voice: String, input: String,
                          speed: Float, instructions: String,
                          format: String = "mp3"): JSONObject {
        val body = JSONObject()
            .put("model", model).put("voice", voice).put("input", input)
            .put("response_format", format.ifBlank { "mp3" })
        if (speed != 1.0f) body.put("speed", speed.toDouble())
        // instructions is a gpt-4o-mini-tts feature; older tts-1 models reject it.
        if (instructions.isNotBlank() && !model.startsWith("tts-1"))
            body.put("instructions", instructions.trim())
        return body
    }

    fun elevenLabsBody(text: String, modelId: String): JSONObject = JSONObject()
        .put("text", text)
        .put("model_id", modelId.ifBlank { "eleven_multilingual_v2" })
        .put("voice_settings", JSONObject()
            .put("stability", 0.5).put("similarity_boost", 0.75))
}

/** Provider-specific error messages in the current UI language. Pure mapping — unit-tested. */
object ProviderErrors {
    fun extractMessage(body: String): String = try {
        val o = JSONObject(body)
        o.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
            ?: o.optString("message").takeIf { it.isNotBlank() }
            ?: o.optJSONObject("detail")?.optString("message")?.takeIf { it.isNotBlank() }
            ?: o.optString("detail").takeIf { it.isNotBlank() }
            ?: ""
    } catch (e: Exception) { "" }

    fun http(provider: String, model: String, code: Int, body: String): String {
        val detail = extractMessage(body).take(180)
        val suffix = if (detail.isNotBlank()) " ($detail)" else ""
        return when (code) {
            400 -> tr("$provider رفض الطلب (400). اتأكد من اسم النموذج والإعدادات.$suffix",
                "$provider rejected the request (400). Check the model name and settings.$suffix")
            401, 403 -> tr("مفتاح $provider اترفض ($code). اتأكد إن المفتاح صح ومفعّل من الإعدادات.$suffix",
                "The $provider API key was rejected ($code). Check that the key is correct and active in Settings.$suffix")
            404 -> tr("النموذج أو العنوان مش موجود عند $provider (404)" +
                (if (model.isNotBlank()) ": النموذج '$model'" else "") +
                ". اتأكد من اسم النموذج وعنوان الأساس، أو اجلب قائمة النماذج من الإعدادات.$suffix",
                "The model or address was not found at $provider (404)" +
                (if (model.isNotBlank()) ": model '$model'" else "") +
                ". Check the model name and base URL, or fetch the model list in Settings.$suffix")
            408, 504 -> tr("$provider اتأخر في الرد ($code). حاول تاني.",
                "$provider took too long to respond ($code). Try again.")
            413 -> tr("النص طويل على $provider (413). قلّل عدد الأخبار وحاول تاني.",
                "The text is too long for $provider (413). Reduce the number of stories and try again.")
            429 -> tr("وصلت لحد استخدام $provider (429). استنى شوية وحاول تاني، أو جرّب نموذج أرخص.",
                "You have reached the $provider usage limit (429). Wait a little and try again, or try a cheaper model.")
            in 500..599 -> tr("خدمة $provider فيها مشكلة دلوقتي ($code). حاول تاني بعد شوية.$suffix",
                "The $provider service is having a problem right now ($code). Try again in a little while.$suffix")
            else -> tr("خطأ من $provider ($code).$suffix",
                "Error from $provider ($code).$suffix")
        }
    }

    fun io(provider: String, baseUrl: String, e: Exception): String {
        val local = ProviderConfig("", provider, baseUrl, "", "").isLocal
        return when (e) {
            is UnknownHostException -> tr(
                "معرفناش نوصل لـ $provider: العنوان '$baseUrl' مش بيتحل. اتأكد من عنوان الأساس والنت.",
                "Could not reach $provider: the address '$baseUrl' does not resolve. Check the base URL and your connection.")
            is ConnectException -> if (local) tr(
                "السيرفر المحلي $provider مش شغال أو مش واصلين له على '$baseUrl'. " +
                    "اتأكد إنه شغال، وإن العنوان صح (على الموبايل localhost يعني الموبايل نفسه؛ " +
                    "لو السيرفر على كمبيوتر حط IP الشبكة بتاعه).",
                "The local $provider server is not running, or we cannot reach it at '$baseUrl'. " +
                    "Make sure it is running and the address is right (on the phone, localhost means the phone itself; " +
                    "if the server is on a computer, enter that computer's network IP).")
            else tr("معرفناش نتصل بـ $provider على '$baseUrl'. اتأكد من العنوان والنت.",
                "Could not connect to $provider at '$baseUrl'. Check the address and your connection.")
            is SocketTimeoutException -> tr(
                "$provider اتأخر قوي في الرد. لو نموذج محلي، ممكن يكون بيحمّل أول مرة — حاول تاني.",
                "$provider timed out. If it is a local model, it may still be loading for the first time — try again.")
            else -> tr("مشكلة اتصال مع $provider: ${e.message ?: "خطأ غير معروف"}",
                "Connection problem with $provider: ${e.message ?: "unknown error"}")
        }
    }
}

// ---------- HTTP execution ----------

object ProviderHttp {
    private fun request(cfg: ProviderConfig, path: String, body: JSONObject?,
                        extra: Map<String, String> = emptyMap()): Request {
        val b = Request.Builder()
            .url("${OpenAiWire.normalizeBase(cfg.baseUrl)}$path")
            .header("User-Agent", Net.UA)
        if (cfg.apiKey.isNotBlank() && cfg.authHeader.isNotBlank())
            b.header(cfg.authHeader, "${cfg.authPrefix}${cfg.apiKey}")
        OpenAiWire.parseExtraHeaders(cfg.extraHeaders).forEach { (k, v) -> b.header(k, v) }
        extra.forEach { (k, v) -> b.header(k, v) }
        if (body != null) b.post(body.toString().toRequestBody("application/json".toMediaType()))
        return b.build()
    }

    private fun clientFor(cfg: ProviderConfig) =
        if (cfg.timeoutSec in 5..600 && cfg.timeoutSec != 90)
            Net.client.newBuilder()
                .readTimeout(cfg.timeoutSec.toLong(), java.util.concurrent.TimeUnit.SECONDS)
                .build()
        else Net.client

    private fun <T> withRetry(cfg: ProviderConfig, block: () -> T): T {
        var last: Exception? = null
        repeat(cfg.retryCount.coerceIn(0, 5) + 1) { attempt ->
            try { return block() }
            catch (e: ApiException) {
                last = e
                // Only retry transient failures (rate limit / server / timeout).
                val transient = listOf("(429)", "(500)", "(502)", "(503)", "(504)", "اتأخر", "timed out", "took too long")
                    .any { e.message?.contains(it) == true }
                if (!transient || attempt >= cfg.retryCount) throw e
                Thread.sleep(800L * (attempt + 1))
            }
        }
        throw last ?: ApiException(tr("خطأ غير معروف", "Unknown error"))
    }

    fun postJson(cfg: ProviderConfig, path: String, body: JSONObject): JSONObject =
        withRetry(cfg) {
            try {
                val merged = BodyMerge.merge(JSONObject(body.toString()), cfg.extraBody)
                clientFor(cfg).newCall(request(cfg, path, merged)).execute().use { r ->
                    val text = r.body.string()
                    if (!r.isSuccessful)
                        throw ApiException(ProviderErrors.http(cfg.displayName, cfg.model, r.code, text))
                    try { JSONObject(text) } catch (e: Exception) {
                        throw ApiException(tr("${cfg.displayName} رجع رد مش مفهوم. اتأكد إن عنوان الأساس صح.",
                            "${cfg.displayName} returned a response we could not understand. Check that the base URL is correct."))
                    }
                }
            } catch (e: ApiException) { throw e }
            catch (e: IOException) { throw ApiException(ProviderErrors.io(cfg.displayName, cfg.baseUrl, e)) }
        }

    fun postBytes(cfg: ProviderConfig, path: String, body: JSONObject,
                  extra: Map<String, String> = emptyMap()): ByteArray = withRetry(cfg) {
        try {
            val merged = BodyMerge.merge(JSONObject(body.toString()), cfg.extraBody)
            clientFor(cfg).newCall(request(cfg, path, merged, extra)).execute().use { r ->
                if (!r.isSuccessful) {
                    val text = try { r.body.string() } catch (e: Exception) { "" }
                    throw ApiException(ProviderErrors.http(cfg.displayName, cfg.model, r.code, text))
                }
                val bytes = r.body.bytes()
                if (bytes.isEmpty())
                    throw ApiException(tr("${cfg.displayName} رجع صوت فاضي. جرّب صوت أو نموذج تاني.",
                        "${cfg.displayName} returned empty audio. Try another voice or model."))
                bytes
            }
        } catch (e: ApiException) { throw e }
        catch (e: IOException) { throw ApiException(ProviderErrors.io(cfg.displayName, cfg.baseUrl, e)) }
    }

    fun getJson(cfg: ProviderConfig, path: String): JSONObject {
        try {
            clientFor(cfg).newCall(request(cfg, path, null)).execute().use { r ->
                val text = r.body.string()
                if (!r.isSuccessful)
                    throw ApiException(ProviderErrors.http(cfg.displayName, cfg.model, r.code, text))
                return try { JSONObject(text) } catch (e: Exception) {
                    throw ApiException(tr("${cfg.displayName} رجع رد مش مفهوم. اتأكد إن عنوان الأساس صح.",
                            "${cfg.displayName} returned a response we could not understand. Check that the base URL is correct."))
                }
            }
        } catch (e: ApiException) { throw e }
        catch (e: IOException) { throw ApiException(ProviderErrors.io(cfg.displayName, cfg.baseUrl, e)) }
    }
}

// ---------- Summarizer dispatcher ----------

object Summarizers {
    fun config(settings: Settings): ProviderConfig = settings.summarizerConfig()
    fun ready(settings: Settings) = config(settings).ready("sum")
    fun nameAr(settings: Settings) = config(settings).nameAr
    /** Provider name in the current UI language. */
    fun displayName(settings: Settings) = config(settings).displayName
    fun modelAr(settings: Settings) = config(settings).model

    private fun vars(settings: Settings): Map<String, String> = mapOf(
        "dialect" to ScriptPrompts.dialectText(settings.dialect),
        "tone" to settings.tone,
        "length" to ScriptPrompts.lengthText(settings.summaryLength),
        "date" to java.text.SimpleDateFormat("EEEE d MMMM yyyy",
            java.util.Locale(when (settings.dialect) {
                "english" -> "en"; "french" -> "fr"; "spanish" -> "es"; "german" -> "de"
                "turkish" -> "tr"; "urdu" -> "ur"; "hindi" -> "hi"; "indonesian" -> "id"
                "portuguese" -> "pt"; else -> "ar"
            })).format(java.util.Date()),
        "region" to Regions.byId(settings.regionId).displayName)

    fun summarize(settings: Settings, storiesIn: List<Story>): List<Chunk> {
        val stories = storiesIn.map { it.cleaned() }
        val items = stories.mapIndexed { idx, s ->
            "${idx + 1}. [${s.source} | ${s.category}] ${s.title}\n${s.description}"
        }.joinToString("\n\n")
        val prompt = if (settings.promptBriefing.isNotBlank())
            PromptTemplates.ensureBriefingContract(PromptTemplates.render(
                settings.promptBriefing,
                vars(settings) + mapOf("count" to stories.size.toString(), "items" to items)))
        else ScriptPrompts.briefing(stories, settings.dialect, settings.tone,
            settings.summaryLength, settings.greetingText, settings.signOffText)
        return Gemini.parseScript(completeWithFallback(settings, prompt), stories)
    }

    fun summarizeOne(settings: Settings, storyIn: Story): String {
        val story = storyIn.cleaned()
        val prompt = if (settings.promptOne.isNotBlank())
            PromptTemplates.ensureOneContract(PromptTemplates.render(
                settings.promptOne, vars(settings) + mapOf(
                    "title" to story.title, "source" to story.source,
                    "category" to story.category, "description" to story.description)))
        else ScriptPrompts.one(story, settings.dialect, settings.tone, settings.summaryLength)
        return Gemini.parseOneSummary(completeWithFallback(settings, prompt), story, settings.dialect)
    }

    /**
     * AI editor stage (v2.0.2): headlines/snippets only, same provider +
     * fallback chain as summarizing. Returns picks in rank order; throws
     * on provider failure / unusable reply so the caller can fall back
     * to heuristic ranking. Also returns the prompt for usage accounting.
     */
    fun editSelect(settings: Settings, candidates: List<Candidate>,
                   want: Int): Pair<List<EditorPick>, String> {
        val region = Regions.byId(settings.regionId)
        val vars = vars(settings) + mapOf(
            "count" to want.toString(),
            "interests" to settings.interests.ifBlank {
                tr("مش مكتوب اهتمامات خاصة — اختر الأهم عمومًا لشخص من المنطقة دي.",
                   "No specific interests written — choose what matters most generally to someone in this region.") },
            "follow" to settings.followKeywords.ifBlank { "-" },
            "block" to settings.blockKeywords.ifBlank { "-" },
            "categories" to candidates.map { it.story.category }.distinct()
                .joinToString(", "),
            "strictness" to settings.editorStrictness,
            "region" to region.displayName)
        val prompt = EditorialLogic.editorPrompt(
            settings.promptEditor, vars, candidates, System.currentTimeMillis())
        val raw = completeWithFallback(settings, prompt)
        val picks = EditorialLogic.parseEditorResponse(raw, candidates.size, want)
        if (picks.isEmpty()) throw ApiException(tr(
            "المحرر الذكي رد بصيغة مش مفهومة.",
            "The AI editor replied in a format we could not use."))
        return picks to prompt
    }

    /** Primary provider, then the configured fallback chain, announcing switches. */
    private fun completeWithFallback(settings: Settings, prompt: String): String {
        val chain = mutableListOf(config(settings))
        if (settings.fallbackEnabled) {
            chain += ProviderProfiles.fallbackOrder("", settings.fallbackChain("sum"),
                settings.providerProfiles("sum")).map { settings.profileConfig("sum", it) }
        }
        var lastError: Exception? = null
        for ((i, cfg) in chain.withIndex()) {
            try {
                val out = complete(cfg, prompt)
                if (i > 0) ProviderEvents.announce(tr(
                    "الملخّص الأساسي فشل، فاستخدمنا البديل ${cfg.displayName} ونجح.",
                    "The main summarizer failed, so we used the fallback ${cfg.displayName}, and it worked."))
                return out
            } catch (e: Exception) {
                lastError = e
                if (i < chain.size - 1) ProviderEvents.announce(tr(
                    "فشل الملخّص ${cfg.displayName}: ${e.message} بنجرّب البديل اللي بعده…",
                    "Summarizer ${cfg.displayName} failed: ${e.message} Trying the next fallback…"))
            }
        }
        throw lastError ?: ApiException(tr("مفيش خدمة تلخيص مهيأة.", "No summarizer provider is set up."))
    }

    private fun complete(cfg: ProviderConfig, prompt: String): String =
        if (cfg.presetId == "gemini")
            Gemini.complete(cfg.apiKey, cfg.model, prompt)
        else OpenAiWire.parseChatText(ProviderHttp.postJson(
            cfg, cfg.endpointPath.ifBlank { "/chat/completions" },
            OpenAiWire.chatRequestBody(cfg.model, prompt,
                cfg.temperature, cfg.topP, cfg.maxTokens)))

    /** Model ids for the fetch-models pick-list (OpenAI-compatible only). */
    fun fetchModels(settings: Settings): List<String> {
        val cfg = config(settings)
        if (cfg.presetId == "gemini") return Gemini.fetchModels(cfg.apiKey)
        val models = OpenAiWire.parseModels(ProviderHttp.getJson(cfg, "/models"))
        if (models.isEmpty())
            throw ApiException(tr("${cfg.displayName} مردش بقائمة نماذج. اكتب اسم النموذج يدويًا.",
                "${cfg.displayName} did not return a model list. Type the model name manually."))
        return models
    }

    /** Spoken test result in the UI language; throws ApiException on failure. */
    fun testConnection(settings: Settings): String {
        val cfg = config(settings)
        if (!cfg.ready("sum")) throw ApiException(cfg.missingAr("sum") + ".")
        return if (cfg.presetId == "gemini") {
            Gemini.fetchModels(cfg.apiKey)
            tr("الاتصال بـ Gemini شغال والمفتاح مقبول.",
                "The connection to Gemini works and the key was accepted.")
        } else {
            val models = OpenAiWire.parseModels(ProviderHttp.getJson(cfg, "/models"))
            when {
                models.isEmpty() -> tr("وصلنا لـ ${cfg.displayName}، بس مردش بقائمة نماذج.",
                    "We reached ${cfg.displayName}, but it did not return a model list.")
                cfg.model.isNotBlank() && cfg.model !in models -> tr(
                    "وصلنا لـ ${cfg.displayName}، بس النموذج '${cfg.model}' مش في قائمته (${models.size} نموذج). " +
                        "اجلب النماذج من الإعدادات واختار واحد منها.",
                    "We reached ${cfg.displayName}, but the model '${cfg.model}' is not in its list (${models.size} models). " +
                        "Fetch the models in Settings and pick one of them.")
                else -> tr("الاتصال بـ ${cfg.displayName} شغال، ولقينا ${models.size} نموذج.",
                    "The connection to ${cfg.displayName} works, and we found ${models.size} models.")
            }
        }
    }
}

// ---------- TTS dispatcher ----------

object TtsProviders {
    fun config(settings: Settings): ProviderConfig = settings.ttsConfig()
    fun ready(settings: Settings) = config(settings).ready("tts")
    fun nameAr(settings: Settings) = config(settings).nameAr
    /** Provider name in the current UI language. */
    fun displayName(settings: Settings) = config(settings).displayName

    /** Audio file extension for the selected provider's output. */
    fun extension(settings: Settings): String = when (config(settings).presetId) {
        "gemini", "android" -> "wav"
        "elevenlabs" -> "mp3"
        else -> config(settings).ttsFormat.ifBlank { "mp3" }
            .let { if (it == "pcm") "wav" else it }
    }

    /** Cache fingerprint: changing provider/model/voice/style invalidates audio. */
    fun fingerprint(settings: Settings): String {
        val c = config(settings)
        return listOf(c.presetId, c.baseUrl, c.model, c.voice,
            settings.style, c.instructions).joinToString("|")
    }

    /**
     * Synthesize one chunk to playable audio bytes. [voiceOverride] is used by
     * the Gemini voice-picker preview. Android TTS writes its own WAV file and
     * is handled by [synthesizeToFile] callers via [AndroidTts] — here it also
     * returns bytes by way of a temp file so every caller shares one path.
     */
    /** Primary + fallback chain configs (Android entries handled by caller). */
    fun chainConfigs(settings: Settings): List<ProviderConfig> {
        val chain = mutableListOf(config(settings))
        if (settings.fallbackEnabled) {
            chain += ProviderProfiles.fallbackOrder("", settings.fallbackChain("tts"),
                settings.providerProfiles("tts")).map { settings.profileConfig("tts", it) }
        }
        return chain
    }

    fun synthesize(settings: Settings, text: String, voiceOverride: String? = null): ByteArray =
        synthesizeConfig(settings, config(settings), text, voiceOverride)

    fun synthesizeConfig(settings: Settings, cfg: ProviderConfig, textIn: String,
                         voiceOverride: String? = null): ByteArray {
        val text = FeedParser.cleanText(textIn)
        return when (cfg.presetId) {
            "gemini" -> Gemini.synthesize(cfg.apiKey, cfg.model,
                voiceOverride ?: cfg.voice, settings.style, text)
            "elevenlabs" -> ProviderHttp.postBytes(cfg,
                "/text-to-speech/${cfg.voice}?output_format=mp3_44100_128",
                OpenAiWire.elevenLabsBody(text, cfg.model),
                extra = mapOf("xi-api-key" to cfg.apiKey, "Accept" to "audio/mpeg"))
            "android" -> throw ApiException(tr(
                "صوت الجهاز بيشتغل من مسار الملفات الداخلي، مش من هنا.",
                "The device voice runs through the internal file path, not from here."))
            else -> ProviderHttp.postBytes(cfg,
                cfg.endpointPath.ifBlank { "/audio/speech" },
                OpenAiWire.speechRequestBody(cfg.model,
                    voiceOverride ?: cfg.voice.ifBlank { "alloy" },
                    text, settings.speed, cfg.instructions, cfg.ttsFormat))
        }
    }
}
