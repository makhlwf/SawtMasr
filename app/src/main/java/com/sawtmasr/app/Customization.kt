package com.sawtmasr.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * v2.0.0 "everything customizable / self-fixable" layer: OPML import/export,
 * prompt templating, provider profiles + fallback chains, settings
 * export/import, chunk splitting, URL templates and the diagnostics error
 * log. Pure logic first (unit-tested), thin Android wrappers after.
 */

// ---------- Prompt templating ----------

object PromptTemplates {
    val variablesAr = "{dialect} اللهجة/لغة الملخص • {tone} النبرة • {length} طول الملخص • " +
        "{count} عدد الأخبار • {date} تاريخ النهارده • {region} الدولة/المنطقة • " +
        "{items} نص الأخبار (للنشرة) • {title} و{source} و{category} و{description} (لخبر واحد)"
    val variablesEn = "{dialect} summary dialect/language • {tone} tone • {length} summary length • " +
        "{count} number of stories • {date} today's date • {region} country/region • " +
        "{items} story text (for the briefing) • {title}, {source}, {category} and {description} (for one story)"
    /** Variable help text in the current UI language. */
    val variables: String get() = tr(variablesAr, variablesEn)

    fun render(template: String, vars: Map<String, String>): String {
        var out = template
        vars.forEach { (k, v) -> out = out.replace("{$k}", v) }
        return out
    }

    /** Guarantee the JSON contract even if the user edited it out of the prompt. */
    fun ensureBriefingContract(prompt: String): String =
        if (prompt.contains("\"stories\"")) prompt
        else prompt + "\n\nReturn ONLY valid JSON, no markdown, in this exact shape:\n" +
            "{\"intro\":\"...\",\"stories\":[{\"index\":1,\"spoken\":\"...\"}],\"outro\":\"...\"}\n" +
            "\"index\" must match the item number. Include every item exactly once, in order."

    fun ensureOneContract(prompt: String): String =
        if (prompt.contains("\"spoken\"")) prompt
        else prompt + "\n\nReturn ONLY valid JSON, no markdown: {\"spoken\":\"...\"}"
}

// ---------- OPML ----------

object Opml {
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;")
        .replace(">", "&gt;").replace("\"", "&quot;")

    fun build(feeds: List<CustomFeed>,
              title: String = tr("صوت الأخبار — مصادري", "Sawt Al-Akhbar — my sources")): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<opml version=\"2.0\">\n")
        sb.append("<head><title>").append(esc(title)).append("</title></head>\n<body>\n")
        feeds.forEach { f ->
            sb.append("<outline type=\"rss\" text=\"").append(esc(f.name))
                .append("\" title=\"").append(esc(f.name))
                .append("\" xmlUrl=\"").append(esc(f.url)).append("\"/>\n")
        }
        sb.append("</body>\n</opml>")
        return sb.toString()
    }

    /** Tolerant OPML parse: every outline with an xmlUrl becomes a feed. Pure. */
    fun parse(raw: String): List<CustomFeed> {
        val out = mutableListOf<CustomFeed>()
        val outlineRe = Regex("(?is)<outline\\b([^>]*)/?>")
        val attrRe = Regex("""([\w-]+)\s*=\s*"([^"]*)"|([\w-]+)\s*=\s*'([^']*)'""")
        for (m in outlineRe.findAll(raw)) {
            val attrs = mutableMapOf<String, String>()
            for (a in attrRe.findAll(m.groupValues[1])) {
                val k = a.groupValues[1].ifBlank { a.groupValues[3] }.lowercase()
                val v = a.groupValues[2].ifBlank { a.groupValues[4] }
                attrs[k] = FeedParser.decodeEntities(v)
            }
            val url = attrs["xmlurl"]?.trim().orEmpty()
            if (url.isBlank() || !(url.startsWith("http://") || url.startsWith("https://"))) continue
            val name = attrs["title"]?.takeIf { it.isNotBlank() }
                ?: attrs["text"]?.takeIf { it.isNotBlank() }
                ?: CustomFeeds.hostName(url)
            out.add(CustomFeed("opml_${out.size}_${url.hashCode().toUInt()}", name, url, true))
        }
        return out.distinctBy { it.url }
    }
}

// ---------- Custom source URL templates ----------

object UrlTemplates {
    /**
     * Custom source URLs may contain {lang}, {country} and {query} so one
     * saved source follows the selected region. {query} is the feed name.
     * Pure — unit-tested.
     */
    fun resolve(url: String, region: Region, query: String): String = url
        .replace("{lang}", region.hl)
        .replace("{country}", region.gl)
        .replace("{query}", URLEncoder.encode(query, "UTF-8").replace("+", "%20"))

    fun googleSearchFeed(query: String, region: Region): CustomFeed {
        val q = URLEncoder.encode(query.trim(), "UTF-8").replace("+", "%20")
        return CustomFeed(
            id = "gsearch_${System.currentTimeMillis()}",
            name = tr("بحث أخبار جوجل: ${query.trim()}", "Google News search: ${query.trim()}"),
            url = "https://news.google.com/rss/search?q=$q&hl=${region.hl}&gl=${region.gl}" +
                "&ceid=${region.gl}:${region.ceidLang}",
            on = true)
    }
}

// ---------- Provider profiles + fallback ----------

/**
 * A named, saved provider configuration. The API key itself lives in the
 * encrypted store under profile_<kind>_<id>; everything else is in JSON.
 */
data class ProviderProfile(
    val id: String, val name: String, val presetId: String,
    val baseUrl: String, val model: String, val voice: String = "",
    val headers: String = "", val instructions: String = "",
    val endpointPath: String = "", val authHeader: String = "Authorization",
    val authPrefix: String = "Bearer ", val extraBody: String = "",
    val temperature: Double = 0.4, val topP: Double = -1.0, val maxTokens: Int = 0,
    val timeoutSec: Int = 90, val retryCount: Int = 0, val ttsFormat: String = "mp3"
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("presetId", presetId)
        .put("baseUrl", baseUrl).put("model", model).put("voice", voice)
        .put("headers", headers).put("instructions", instructions)
        .put("endpointPath", endpointPath).put("authHeader", authHeader)
        .put("authPrefix", authPrefix).put("extraBody", extraBody)
        .put("temperature", temperature).put("topP", topP).put("maxTokens", maxTokens)
        .put("timeoutSec", timeoutSec).put("retryCount", retryCount)
        .put("ttsFormat", ttsFormat)

    companion object {
        fun fromJson(o: JSONObject): ProviderProfile? {
            val id = o.optString("id"); if (id.isBlank()) return null
            return ProviderProfile(
                id, o.optString("name").ifBlank { id }, o.optString("presetId", "custom"),
                o.optString("baseUrl"), o.optString("model"), o.optString("voice"),
                o.optString("headers"), o.optString("instructions"),
                o.optString("endpointPath"), o.optString("authHeader", "Authorization"),
                o.optString("authPrefix", "Bearer "), o.optString("extraBody"),
                o.optDouble("temperature", 0.4), o.optDouble("topP", -1.0),
                o.optInt("maxTokens", 0), o.optInt("timeoutSec", 90),
                o.optInt("retryCount", 0), o.optString("ttsFormat", "mp3"))
        }
    }
}

object ProviderProfiles {
    fun parse(json: String): List<ProviderProfile> = try {
        val arr = JSONArray(json)
        (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(ProviderProfile::fromJson) }
    } catch (e: Exception) { emptyList() }

    fun serialize(list: List<ProviderProfile>): String =
        JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()

    /** Fallback order: primary first, then chain profiles not already tried. Pure. */
    fun fallbackOrder(primaryId: String, chainIds: List<String>,
                      profiles: List<ProviderProfile>): List<ProviderProfile> {
        val byId = profiles.associateBy { it.id }
        val seen = mutableSetOf(primaryId)
        return chainIds.mapNotNull { byId[it] }.filter { seen.add(it.id) }
    }
}

// ---------- Extra JSON body merging ----------

object BodyMerge {
    /** Merge user-supplied extra JSON fields into a request body. Pure. */
    fun merge(base: JSONObject, extraJson: String): JSONObject {
        val t = extraJson.trim(); if (t.isEmpty()) return base
        return try {
            val extra = JSONObject(t)
            val keys = extra.keys()
            while (keys.hasNext()) { val k = keys.next(); base.put(k, extra.opt(k)) }
            base
        } catch (e: Exception) { base }
    }
}

// ---------- Chunk splitting (TTS input size) ----------

object ChunkSplitter {
    /** Split long spoken text into <=maxChars pieces on sentence boundaries. Pure. */
    fun splitText(text: String, maxChars: Int): List<String> {
        if (maxChars <= 0 || text.length <= maxChars) return listOf(text)
        val sentences = text.split(Regex("(?<=[.!؟…])\\s+")).filter { it.isNotBlank() }
        if (sentences.size <= 1) {
            // No sentence boundaries: hard-split on spaces.
            val out = mutableListOf<String>(); var rest = text
            while (rest.length > maxChars) {
                var cut = rest.lastIndexOf(' ', maxChars)
                if (cut <= 0) cut = maxChars
                out.add(rest.substring(0, cut).trim()); rest = rest.substring(cut).trim()
            }
            if (rest.isNotBlank()) out.add(rest)
            return out
        }
        val out = mutableListOf<String>(); val cur = StringBuilder()
        for (s in sentences) {
            if (cur.isNotEmpty() && cur.length + 1 + s.length > maxChars) {
                out.add(cur.toString()); cur.clear()
            }
            if (s.length > maxChars) {
                if (cur.isNotEmpty()) { out.add(cur.toString()); cur.clear() }
                out += splitText(s, maxChars)
            } else {
                if (cur.isNotEmpty()) cur.append(' ')
                cur.append(s)
            }
        }
        if (cur.isNotEmpty()) out.add(cur.toString())
        return out
    }

    fun splitChunks(chunks: List<Chunk>, maxChars: Int): List<Chunk> {
        if (maxChars <= 0) return chunks
        return chunks.flatMap { c ->
            val parts = splitText(c.text, maxChars)
            if (parts.size <= 1) listOf(c)
            else parts.mapIndexed { i, p ->
                c.copy(title = "${c.title} (${i + 1}/${parts.size})", text = p)
            }
        }
    }
}

// ---------- Settings export / import ----------

object SettingsBackup {
    const val FORMAT = "sawt-akhbar-settings-v1"

    /**
     * Build the export JSON from a plain settings map. API keys are excluded
     * unless [includeKeys] (explicit, warned choice in the UI). Pure.
     */
    fun build(values: Map<String, Any?>, includeKeys: Boolean,
              keys: Map<String, String> = emptyMap()): String {
        val root = JSONObject().put("format", FORMAT)
            .put("exportedAt", System.currentTimeMillis())
        val settings = JSONObject()
        values.forEach { (k, v) ->
            when (v) {
                is String, is Boolean, is Int, is Long, is Float, is Double -> settings.put(k, v)
            }
        }
        root.put("settings", settings)
        if (includeKeys) {
            val k = JSONObject()
            keys.filterValues { it.isNotBlank() }.forEach { (name, v) -> k.put(name, v) }
            root.put("apiKeys", k)
        }
        return root.toString(2)
    }

    data class Parsed(val values: Map<String, Any?>, val keys: Map<String, String>)

    /** Parse an export; returns null for anything that isn't our format. Pure. */
    fun parse(raw: String): Parsed? = try {
        val root = JSONObject(raw.trim())
        if (root.optString("format") != FORMAT) null
        else {
            val s = root.optJSONObject("settings") ?: JSONObject()
            val values = mutableMapOf<String, Any?>()
            val keys = s.keys()
            while (keys.hasNext()) { val k = keys.next(); values[k] = s.opt(k) }
            val apiKeys = mutableMapOf<String, String>()
            root.optJSONObject("apiKeys")?.let { o ->
                val ks = o.keys()
                while (ks.hasNext()) { val k = ks.next(); apiKeys[k] = o.optString(k) }
            }
            Parsed(values, apiKeys)
        }
    } catch (e: Exception) { null }
}

// ---------- Diagnostics error log (never contains keys) ----------

object ErrorLog {
    private fun file(ctx: Context) = File(ctx.filesDir, "error_log.txt")
    private val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    /** Strip anything that looks like a key/token before writing. Pure. */
    fun scrub(msg: String): String = msg
        .replace(Regex("(?i)(api[_-]?key|authorization|bearer|xi-api-key)\\s*[:=]?\\s*\\S+"),
            "$1 " + tr("[محذوف]", "[removed]"))
        .replace(Regex("sk-[A-Za-z0-9_\\-]{8,}"), tr("[مفتاح محذوف]", "[key removed]"))
        .replace(Regex("AIza[A-Za-z0-9_\\-]{10,}"), tr("[مفتاح محذوف]", "[key removed]"))
        .take(500)

    fun log(ctx: Context, msg: String) {
        try {
            val f = file(ctx)
            val lines = if (f.exists()) f.readLines() else emptyList()
            val entry = "${fmt.format(Date())}  ${scrub(msg)}"
            f.writeText((lines + entry).takeLast(200).joinToString("\n"))
        } catch (e: Exception) { /* diagnostics are best-effort */ }
    }

    fun read(ctx: Context): List<String> = try {
        val f = file(ctx); if (f.exists()) f.readLines().filter { it.isNotBlank() } else emptyList()
    } catch (e: Exception) { emptyList() }

    fun clear(ctx: Context) { try { file(ctx).delete() } catch (e: Exception) { } }
}

/** Announcement hook so provider fallback can speak through the UI. */
object ProviderEvents {
    @Volatile var announce: (String) -> Unit = {}
}
