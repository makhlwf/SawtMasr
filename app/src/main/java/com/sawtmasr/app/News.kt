package com.sawtmasr.app

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The live news feed behind the "أحدث الأخبار" screen: every enabled source
 * fetched together, de-duplicated, newest first, and cached on disk so the list
 * opens instantly (and still opens offline).
 */
object NewsRepository {
    private const val CACHE = "news_cache.json"
    private const val SUMMARY_CACHE = "story_summaries.json"
    const val MAX_ITEMS = 80

    private fun cacheFile(ctx: Context) = File(ctx.filesDir, CACHE)

    data class Snapshot(
        val stories: List<Story>,
        val failures: List<String>,
        val fetchedAt: Long
    )

    /** Pure merge step (unit-tested): newest first, duplicates removed, capped. */
    fun merge(all: List<Story>, limit: Int = MAX_ITEMS): List<Story> =
        Dedupe.dedupe(all.sortedWith(compareByDescending<Story> { it.publishedAt }), perTopicCap = 3)
            .take(limit)

    fun loadCached(ctx: Context): List<Story> = try {
        val f = cacheFile(ctx)
        if (!f.exists()) emptyList() else {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { storyOf(it) } }
        }
    } catch (e: Exception) { emptyList() }

    fun saveCached(ctx: Context, stories: List<Story>) {
        try {
            val arr = JSONArray()
            stories.forEach { s -> arr.put(jsonOf(s)) }
            cacheFile(ctx).writeText(arr.toString())
        } catch (e: Exception) { /* cache is best-effort */ }
    }

    /** Fetches every enabled source in parallel and returns the merged list. */
    suspend fun refresh(ctx: Context, settings: Settings): Snapshot = withContext(Dispatchers.IO) {
        val feeds = Sources.presets.filter { settings.sourceOn(it) }.toMutableList()
        if (settings.customRss.isNotBlank())
            feeds.add(FeedSource("custom", "مصدر مخصص", "مخصص", settings.customRss.trim(), true))
        if (feeds.isEmpty())
            return@withContext Snapshot(loadCached(ctx), listOf("مفيش مصادر مفعّلة. فعّل مصدر من الإعدادات."), System.currentTimeMillis())
        val results = coroutineScope {
            feeds.map { src ->
                async {
                    try {
                        val parsed = FeedParser.parse(Net.getText(src.url), src.name, src.category)
                        val newest = parsed.maxOfOrNull { it.publishedAt } ?: 0
                        settings.setSourceHealth(src.id, "ok|${System.currentTimeMillis()}|$newest|${parsed.size}")
                        parsed to null
                    } catch (e: Exception) {
                        settings.setSourceHealth(src.id, "fail|${System.currentTimeMillis()}|0|${e.message}")
                        emptyList<Story>() to "${src.name}: ${e.message}"
                    }
                }
            }.awaitAll()
        }
        val all = results.flatMap { it.first }
        val failures = results.mapNotNull { it.second }
        val merged = merge(all)
        saveCached(ctx, merged)
        Snapshot(merged, failures, System.currentTimeMillis())
    }

    private fun storyOf(o: JSONObject) = Story(
        o.optString("title"), o.optString("description"), o.optString("link"),
        o.optString("source"), o.optString("category"), o.optLong("publishedAt"),
        o.optString("imageUrl")
    )

    private fun jsonOf(s: Story) = JSONObject()
        .put("title", s.title).put("description", s.description).put("link", s.link)
        .put("source", s.source).put("category", s.category)
        .put("publishedAt", s.publishedAt).put("imageUrl", s.imageUrl)

    // ---- Per-story spoken summaries, cached so reopening is instant ----

    private fun summaryFile(ctx: Context) = File(ctx.filesDir, SUMMARY_CACHE)

    fun cachedSummary(ctx: Context, link: String): String = try {
        val f = summaryFile(ctx)
        if (!f.exists() || link.isBlank()) "" else JSONObject(f.readText()).optString(link)
    } catch (e: Exception) { "" }

    fun saveSummary(ctx: Context, link: String, text: String) {
        if (link.isBlank() || text.isBlank()) return
        try {
            val f = summaryFile(ctx)
            val o = if (f.exists()) try { JSONObject(f.readText()) } catch (e: Exception) { JSONObject() } else JSONObject()
            o.put(link, text)
            // Keep the cache bounded: drop the oldest keys past 200 entries.
            if (o.length() > 200) {
                val keep = o.keys().asSequence().toList().takeLast(200)
                val trimmed = JSONObject()
                keep.forEach { k -> trimmed.put(k, o.optString(k)) }
                f.writeText(trimmed.toString())
            } else f.writeText(o.toString())
        } catch (e: Exception) { /* cache is best-effort */ }
    }
}
