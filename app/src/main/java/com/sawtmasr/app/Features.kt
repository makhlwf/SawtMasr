package com.sawtmasr.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.io.File

// ---------- Profiles / presets ----------

data class Profile(
    val id: String, val name: String, val dialect: String, val tone: String,
    val storyCount: Int, val sources: Set<String>, val voice: String = "",
    val custom: Boolean = false, val regionId: String = "", val nameEn: String = ""
) {
    /** Profile name in the current UI language (custom names stay as typed). */
    val displayName: String get() = tr(name, nameEn.ifBlank { name })
}

object Profiles {
    val builtIn = listOf(
        Profile("morning", "🌅 صباح مصر", "egyptian", "calm presenter", 10,
            setOf("masrawy_egypt", "masrawy_economy"), regionId = "eg", nameEn = "🌅 Egypt Morning"),
        Profile("arab_world", "🌍 الوطن العربي", "msa", "formal news presenter", 12,
            setOf("bbc_arabic", "sky_arabic", "aljazeera", "dw_arabic"), regionId = "global_ar",
            nameEn = "🌍 Arab World"),
        Profile("economy", "💰 اقتصاد وفلوس", "msa", "clear and focused on numbers", 8,
            setOf("masrawy_economy", "aawsat", "bbc_business"), nameEn = "💰 Economy & Money"),
        Profile("sports", "⚽ رياضة", "msa", "energetic sports presenter", 8,
            setOf("bbc_sport", "sky_arabic"), nameEn = "⚽ Sport"),
        Profile("tech", "💻 تكنولوجيا", "msa", "clear and curious", 8,
            setOf("verge", "arstechnica", "bbc_tech"), nameEn = "💻 Technology"),
        Profile("english_world", "🌐 World in English", "english", "formal news presenter", 10,
            setOf("bbc_world", "guardian_world", "aljazeera_en"), regionId = "global_en",
            nameEn = "🌐 World in English"),
        Profile("light", "☕ خفيف من غير سياسة", "msa", "friendly and light", 6,
            setOf("bbc_arabic", "dw_arabic"), nameEn = "☕ Light, No Politics")
    )

    fun custom(settings: Settings): List<Profile> = try {
        val arr = JSONArray(settings.customProfilesJson)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            Profile(
                o.optString("id"), o.optString("name"), o.optString("dialect", "egyptian"),
                o.optString("tone", "calm presenter"), o.optInt("storyCount", 10),
                o.optJSONArray("sources")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() } ?: emptySet(),
                o.optString("voice"), custom = true, regionId = o.optString("regionId")
            )
        }
    } catch (e: Exception) { emptyList() }

    fun all(settings: Settings) = builtIn + custom(settings)

    fun saveCustom(settings: Settings, name: String) {
        val list = custom(settings).toMutableList()
        val id = "custom_${System.currentTimeMillis()}"
        list.add(Profile(id, name, settings.dialect, settings.tone, settings.storyCount,
            Sources.presets.filter { settings.sourceOn(it) }.map { it.id }.toSet(), settings.voice, true,
            regionId = settings.regionId))
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(JSONObject().put("id", p.id).put("name", p.name).put("dialect", p.dialect)
                .put("tone", p.tone).put("storyCount", p.storyCount).put("voice", p.voice).put("regionId", p.regionId)
                .put("sources", JSONArray(p.sources.toList())))
        }
        settings.customProfilesJson = arr.toString()
        settings.activeProfile = id
    }

    fun deleteCustom(settings: Settings, id: String) {
        val list = custom(settings).filter { it.id != id }
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(JSONObject().put("id", p.id).put("name", p.name).put("dialect", p.dialect)
                .put("tone", p.tone).put("storyCount", p.storyCount).put("voice", p.voice).put("regionId", p.regionId)
                .put("sources", JSONArray(p.sources.toList())))
        }
        settings.customProfilesJson = arr.toString()
        if (settings.activeProfile == id) settings.activeProfile = "morning"
    }

    fun apply(settings: Settings, p: Profile) {
        settings.dialect = p.dialect; settings.tone = p.tone; settings.storyCount = p.storyCount
        if (p.voice.isNotBlank()) settings.voice = p.voice
        if (p.regionId.isNotBlank()) settings.regionId = p.regionId
        Sources.presets.forEach { settings.setSourceOn(it, it.id in p.sources) }
        settings.activeProfile = p.id
    }
}

// ---------- Keyword follow/block + governorate ----------

object KeywordFilter {
    fun parse(raw: String): List<String> =
        raw.split(',', '،', '\n').map { it.trim() }.filter { it.isNotEmpty() }

    /** Blocked stories are removed; followed/governorate matches float to the top. */
    fun apply(stories: List<Story>, follow: List<String>, block: List<String>, governorate: String): List<Story> {
        fun hit(s: Story, kws: List<String>) =
            kws.any { kw -> s.title.contains(kw, true) || s.description.contains(kw, true) }
        val kept = stories.filterNot { hit(it, block) }
        val boost = follow + listOfNotNull(governorate.takeIf { it.isNotBlank() })
        if (boost.isEmpty()) return kept
        return kept.sortedByDescending { if (hit(it, boost)) 1 else 0 }
    }
}

// ---------- Usage / cost estimate ----------

object UsageEstimate {
    // Rough public list prices (USD per 1M tokens) for the default models;
    // shown as an estimate only — actual billing is on the user's Google account.
    private fun pricePerMillion(model: String): Pair<Double, Double> = when {
        model.contains("flash-lite") && !model.contains("tts") -> 0.25 to 1.50
        model.contains("flash") && !model.contains("tts") -> 0.75 to 3.75
        else -> 0.25 to 1.50
    }
    fun tokensApprox(text: String): Int = (text.length / 3.0).toInt().coerceAtLeast(1) // Arabic ~3 chars/token

    /**
     * Per-provider usage note. Dollar estimates only for Gemini (the prices
     * we know); other providers get token/minute counts and no invented price.
     */
    fun note(model: String, inputText: String, outputText: String, audioSeconds: Int,
             providerId: String = "gemini", providerNameAr: String = "Gemini"): String {
        val audioMin = audioSeconds / 60.0
        val audioPart = if (audioSeconds > 0) tr(
            " + صوت حوالي ${"%.1f".format(audioMin)} دقيقة",
            " + about ${"%.1f".format(audioMin)} minutes of audio") else ""
        return if (providerId == "gemini") {
            val (pin, pout) = pricePerMillion(model)
            val cost = tokensApprox(inputText) / 1e6 * pin + tokensApprox(outputText) / 1e6 * pout
            tr("النشرة دي (Gemini): تلخيص حوالي ${"%.4f".format(cost)} دولار$audioPart" +
                " — تقدير تقريبي، والفوترة الفعلية على حسابك في Google.",
               "This briefing (Gemini): summarising cost about ${"%.4f".format(cost)} dollars$audioPart" +
                " — a rough estimate; actual billing is on your Google account.")
        } else {
            tr("النشرة دي ($providerNameAr): تلخيص حوالي ${tokensApprox(inputText)} توكن دخل " +
                "و${tokensApprox(outputText)} توكن خرج$audioPart" +
                " — التكلفة على حسب أسعار $providerNameAr وحسابك عندهم.",
               "This briefing ($providerNameAr): summarising used about ${tokensApprox(inputText)} input tokens " +
                "and ${tokensApprox(outputText)} output tokens$audioPart" +
                " — the cost depends on $providerNameAr pricing and your account with them.")
        }
    }
}

// ---------- Article extraction (enrich thin feed descriptions) ----------

object ArticleExtractor {
    private const val MAX_CHARS = 1800

    /**
     * Layered extraction from raw HTML. Pure function — unit-testable.
     * [maxChars] caps the result: briefing enrichment keeps the short default,
     * the article reading screen asks for the fuller text.
     */
    fun extractFromHtml(html: String, maxChars: Int = MAX_CHARS): String {
        // 1) JSON-LD articleBody
        try {
            val doc = Jsoup.parse(html)
            for (script in doc.select("script[type=application/ld+json]")) {
                val body = findArticleBody(script.data())
                if (body.length >= 200) return FeedParser.cleanText(body).take(maxChars)
            }
            // 2) Readability-style: densest paragraph container
            val paragraphs = doc.select("article p, main p, .article-body p, .story-body p, p")
                .map { it.text().trim() }
                .filter { it.length >= 60 }
                .distinct()
            val joined = paragraphs.joinToString(" ")
            if (joined.length >= 200) return FeedParser.cleanText(joined).take(maxChars)
            // 3) Meta description fallback
            val meta = doc.selectFirst("meta[property=\"og:description\"], meta[name=\"description\"]")
                ?.attr("content")?.trim() ?: ""
            if (meta.isNotBlank()) return FeedParser.cleanText(meta).take(maxChars)
            return FeedParser.cleanText(joined).take(maxChars)
        } catch (e: Exception) { return "" }
    }

    private fun findArticleBody(json: String): String {
        fun search(v: Any?): String {
            when (v) {
                is JSONObject -> {
                    val body = v.optString("articleBody")
                    if (body.length >= 200) return FeedParser.cleanText(body)
                    val keys = v.keys()
                    while (keys.hasNext()) { val r = search(v.opt(keys.next())); if (r.isNotBlank()) return r }
                }
                is JSONArray -> for (i in 0 until v.length()) {
                    val r = search(v.opt(i)); if (r.isNotBlank()) return r
                }
            }
            return ""
        }
        return try { search(JSONObject(json.trim())) } catch (e: Exception) {
            try { search(JSONArray(json.trim())) } catch (e2: Exception) { "" }
        }
    }

    /**
     * Fullest readable text for the article screen: always tries the article
     * page (unlike [enrich], which skips already-rich feed text) and keeps far
     * more of it. Falls back to the feed description on any failure.
     */
    fun fullText(story: Story): String {
        if (story.link.isBlank()) return FeedParser.cleanText(story.description)
        return try {
            val text = extractFromHtml(Net.getHtml(story.link), maxChars = 12_000)
            if (text.length > story.description.length) text else FeedParser.cleanText(story.description)
        } catch (e: Exception) { FeedParser.cleanText(story.description) }
    }

    /** Fetch + extract; returns "" on any failure (feed description is used). */
    fun enrich(story: Story): Story {
        if (story.link.isBlank() || story.description.length >= 280) return story
        return try {
            val html = Net.getHtml(story.link)
            val text = extractFromHtml(html)
            if (text.length > story.description.length) story.copy(description = text) else story
        } catch (e: Exception) { story }
    }
}

// ---------- Briefing history (files + JSON index) ----------

data class HistoryEntry(
    val id: String, val createdAt: Long, val title: String,
    val storyCount: Int, val chunks: List<Chunk>, val stories: List<Story>
) {
    /**
     * Title in the current UI language. The stored [title] is frozen in the
     * language active when the briefing was saved, so the standard
     * "briefing of N stories" form is re-rendered from [storyCount].
     */
    val displayTitle: String get() =
        if (Regex("^(نشرة \\d+ خبر|Briefing of \\d+ stories)$").matches(title.trim()))
            tr("نشرة $storyCount خبر", "Briefing of $storyCount stories")
        else title
}

object HistoryStore {
    private fun dir(ctx: Context) = File(ctx.filesDir, "history").apply { mkdirs() }
    private fun indexFile(ctx: Context) = File(dir(ctx), "index.json")

    fun save(ctx: Context, chunks: List<Chunk>, stories: List<Story>, retentionDays: Int): HistoryEntry {
        val now = System.currentTimeMillis()
        val entry = HistoryEntry(now.toString(), now,
            tr("نشرة ${stories.size} خبر", "Briefing of ${stories.size} stories"),
            stories.size, chunks, stories)
        val all = (listOf(entry) + load(ctx)).distinctBy { it.id }
        val cutoff = now - retentionDays.coerceAtLeast(1) * 24L * 3600 * 1000
        write(ctx, all.filter { it.createdAt >= cutoff }.take(60))
        return entry
    }

    fun load(ctx: Context): List<HistoryEntry> = try {
        val f = indexFile(ctx); if (!f.exists()) emptyList()
        else {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val chunks = o.optJSONArray("chunks")?.let { a ->
                    (0 until a.length()).mapNotNull { j ->
                        val c = a.optJSONObject(j) ?: return@mapNotNull null
                        Chunk(FeedParser.cleanText(c.optString("title")), FeedParser.cleanText(c.optString("source")), FeedParser.cleanText(c.optString("text")), c.optString("link"))
                    }
                } ?: emptyList()
                val stories = o.optJSONArray("stories")?.let { a ->
                    (0 until a.length()).mapNotNull { j ->
                        val s = a.optJSONObject(j) ?: return@mapNotNull null
                        Story(s.optString("title"), s.optString("description"), s.optString("link"),
                            s.optString("source"), s.optString("category"), s.optLong("publishedAt"),
                            s.optString("imageUrl")).cleaned()
                    }
                } ?: emptyList()
                HistoryEntry(o.optString("id"), o.optLong("createdAt"), o.optString("title"),
                    o.optInt("storyCount"), chunks, stories)
            }.sortedByDescending { it.createdAt }
        }
    } catch (e: Exception) { emptyList() }

    fun delete(ctx: Context, id: String) = write(ctx, load(ctx).filter { it.id != id })
    fun clear(ctx: Context) = write(ctx, emptyList())

    private fun write(ctx: Context, entries: List<HistoryEntry>) {
        try {
            val arr = JSONArray()
            entries.forEach { e ->
                arr.put(JSONObject().put("id", e.id).put("createdAt", e.createdAt)
                    .put("title", e.title).put("storyCount", e.storyCount)
                    .put("chunks", JSONArray().apply {
                        e.chunks.forEach { c -> put(JSONObject().put("title", c.title)
                            .put("source", c.source).put("text", c.text).put("link", c.link)) }
                    })
                    .put("stories", JSONArray().apply {
                        e.stories.forEach { s -> put(JSONObject().put("title", s.title)
                            .put("description", s.description).put("link", s.link).put("source", s.source)
                            .put("category", s.category).put("publishedAt", s.publishedAt)
                            .put("imageUrl", s.imageUrl)) }
                    }))
            }
            indexFile(ctx).writeText(arr.toString())
        } catch (e: Exception) { /* history is best-effort */ }
    }
}
