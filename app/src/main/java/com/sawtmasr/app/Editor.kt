package com.sawtmasr.app

import org.json.JSONArray
import org.json.JSONObject

/**
 * v2.0.2 editorial selection. Makhlwf: "send the AI a lot of news, then
 * the summarizer chooses what actually matters to the listener, because
 * most of the news isn't important — most of it is junk."
 *
 * Pipeline: fetch a big pool (default 5x storyCount) -> cluster the same
 * story across sources (source-count = importance signal) -> AI editor
 * stage over headlines/snippets only -> summarize only the selected, in
 * editor rank order. If the editor call fails or returns garbage, a
 * heuristic ranking takes over (never first-N junk, never a failed
 * briefing). Latest-news stays the raw firehose; the briefing is edited.
 */
data class Candidate(
    val story: Story,
    val sourceCount: Int,
    val sources: List<String>
)

data class EditorPick(val candidateIndex: Int, val reason: String)

object EditorialLogic {

    const val MAX_POOL = 80

    fun poolSize(storyCount: Int, multiplier: Int): Int =
        (storyCount.coerceAtLeast(1) * multiplier.coerceIn(1, 10))
            .coerceIn(storyCount.coerceAtLeast(1), MAX_POOL)

    /**
     * Cluster same-story items (similar title or same link). Caller sorts
     * by priority/recency first; the representative keeps the richest
     * description in the cluster. Pure — unit-tested.
     */
    fun cluster(stories: List<Story>, sensitivity: Double = 0.55): List<Candidate> {
        val groups = mutableListOf<MutableList<Story>>()
        for (s in stories.map { it.cleaned() }) {
            val g = groups.firstOrNull { group ->
                group.any { o ->
                    (o.link.isNotEmpty() && o.link == s.link) ||
                        Dedupe.similar(o.title, s.title, sensitivity)
                }
            }
            if (g != null) g.add(s) else groups.add(mutableListOf(s))
        }
        return groups.map { group ->
            val rep = group.first()
            val richest = group.maxByOrNull { it.description.length } ?: rep
            val merged = if (richest.description.length > rep.description.length)
                rep.copy(description = richest.description) else rep
            val sources = group.map { it.source }.filter { it.isNotBlank() }.distinct()
            Candidate(merged, maxOf(1, sources.size), sources)
        }
    }

    // Junk signals: clickbait, celebrity trivia, listicles, ads, horoscopes,
    // repetitive weather/air-quality, minor incidents. One Regex so the
    // Arabic alternatives stay data, not UI strings.
    private val junkRe = Regex(
        "(?i)(you won'?t believe|shocking|click here|horoscope|zodiac|" +
            "celebrity|red carpet|best dressed|top \\d+|\\d+ things|" +
            "sponsored|advertisement|promo code|discount|sale ends|" +
            "air quality index|pollen count|weather forecast for|" +
            "لن تصدق|صادم|اضغط هنا|الأبراج|برجك|حظك اليوم|مشاهير|" +
            "السجادة الحمراء|إعلان ممول|خصم|تخفيضات|جودة الهواء|" +
            "حالة الطقس|درجات الحرارة المتوقعة)")

    fun junkScore(story: Story): Int {
        val text = story.title + " " + story.description
        var score = junkRe.findAll(text).count() * 3
        if (story.title.contains("!")) score += 1
        if (story.title.trim().endsWith("?") || story.title.trim().endsWith('\u061F')) score += 1
        if (story.description.isBlank()) score += 1
        return score
    }

    private fun strictnessFactor(strictness: String): Double = when (strictness) {
        "light" -> 0.6; "strict" -> 1.8; else -> 1.0
    }

    /**
     * Heuristic ranking (editor fallback + pool pre-trim): recency,
     * source-count, source priority weight, followed keywords and
     * governorate boost, junk penalty scaled by strictness, then greedy
     * diversity (same category/source picks get progressively penalized).
     * Pure — unit-tested with junk-vs-important fixtures.
     */
    fun heuristicRank(
        candidates: List<Candidate>, want: Int,
        follow: List<String>, governorate: String,
        sourceWeights: Map<String, Int>, now: Long,
        strictness: String = "balanced", junkFilter: Boolean = true
    ): List<Candidate> {
        if (candidates.isEmpty() || want <= 0) return emptyList()
        val boost = follow + listOfNotNull(governorate.takeIf { it.isNotBlank() })
        fun baseScore(c: Candidate): Double {
            val s = c.story
            val ageHours = if (s.publishedAt > 0)
                ((now - s.publishedAt).coerceAtLeast(0) / 3_600_000.0) else 12.0
            var score = 24.0 / (1.0 + ageHours / 6.0)          // recency
            score += (c.sourceCount - 1).coerceAtMost(5) * 6.0 // carried widely
            score += (sourceWeights[s.source] ?: 0) * 4.0      // user priority
            if (boost.any { kw -> s.title.contains(kw, true) ||
                    s.description.contains(kw, true) }) score += 14.0
            if (junkFilter) score -= junkScore(s) * 5.0 * strictnessFactor(strictness)
            if (s.description.length >= 200) score += 2.0      // substance
            return score
        }
        val scored = candidates.map { it to baseScore(it) }.toMutableList()
        val picked = mutableListOf<Candidate>()
        val catCount = mutableMapOf<String, Int>()
        val srcCount = mutableMapOf<String, Int>()
        while (picked.size < want && scored.isNotEmpty()) {
            val best = scored.maxByOrNull { (c, base) ->
                base - (catCount[c.story.category] ?: 0) * 3.0 -
                    (srcCount[c.story.source] ?: 0) * 4.0
            } ?: break
            scored.remove(best)
            picked.add(best.first)
            catCount[best.first.story.category] =
                (catCount[best.first.story.category] ?: 0) + 1
            srcCount[best.first.story.source] =
                (srcCount[best.first.story.source] ?: 0) + 1
        }
        return picked
    }

    /** Candidate list for the editor prompt: headlines/snippets only. */
    fun candidateList(candidates: List<Candidate>, now: Long): String =
        candidates.mapIndexed { idx, c ->
            val s = c.story
            val ageH = if (s.publishedAt > 0)
                ((now - s.publishedAt).coerceAtLeast(0) / 3_600_000L) else -1L
            val age = if (ageH < 0) "age unknown" else "${ageH}h old"
            val snippet = s.description.replace("\n", " ").take(160)
            "${idx + 1}. [${s.source} | ${s.category} | $age | " +
                "carried by ${c.sourceCount} source(s)] ${s.title}" +
                if (snippet.isNotBlank()) "\n   $snippet" else ""
        }.joinToString("\n")

    /**
     * Default editor prompt. Variables: {region} {interests} {count}
     * {categories} {follow} {block} {strictness} {candidates}.
     * A custom prompt gets the JSON contract + candidate list appended
     * if the user edited them out.
     */
    fun editorPrompt(custom: String, vars: Map<String, String>,
                     candidates: List<Candidate>, now: Long): String {
        val list = candidateList(candidates, now)
        val allVars = vars + ("candidates" to list)
        if (custom.isNotBlank()) {
            var out = PromptTemplates.render(custom, allVars)
            if (!out.contains("\"selected\"")) out +=
                "\n\nReturn ONLY valid JSON, no markdown, in this exact shape:\n" +
                "{\"selected\":[{\"id\":1,\"reason\":\"one short line\"}]}\n" +
                "\"id\" is the candidate number. Best story first."
            if (!out.contains(list.take(40))) out += "\n\nCandidates:\n$list"
            return out
        }
        val editorPromptTemplate = """
You are the editor of "Sawt Al-Akhbar", a personal news radio briefing.
Below are candidate stories. Choose the {count} stories that actually matter to THIS listener, best first, and reject the junk.

Listener region: {region}
What matters to this listener: {interests}
Followed keywords (boost): {follow}
Blocked keywords (never select): {block}
Categories in the pool: {categories}
Junk-filter strictness: {strictness}

Choose by: real-world impact on people's lives, money, safety or rights; genuine novelty (not rehashed or evergreen filler); relevance to the listener's region and stated interests; source quality; recency. A story carried by many sources is usually important.
Explicitly reject junk unless the listener's interests clearly ask for it: clickbait, celebrity trivia, listicles, ads and promotions, horoscopes, repetitive weather or air-quality updates, minor local incidents with no wider significance, and duplicate angles on the same event.
Diversity: no two stories on the same event, spread across categories, do not let one source dominate.

Return ONLY valid JSON, no markdown, in this exact shape:
{"selected":[{"id":1,"reason":"one short line why this matters"}]}
"id" is the candidate number below. Exactly {count} entries, best first. Reasons in the listener's summary language if obvious, else English.

Candidates:
{candidates}
""".trimIndent()
        return PromptTemplates.render(editorPromptTemplate, allVars)
    }

    /**
     * Parse the editor reply: {"selected":[{"id":n,"reason":"…"}]},
     * tolerating {"ids":[…]}, bare arrays, code fences and junk around
     * the JSON. Unknown/duplicate ids dropped; empty = unusable.
     * Pure — unit-tested.
     */
    fun parseEditorResponse(raw: String, candidateCount: Int,
                            want: Int): List<EditorPick> {
        val cleaned = raw.trim().removePrefix("```json").removePrefix("```")
            .removeSuffix("```").trim()
        val picks = mutableListOf<EditorPick>()
        fun add(id: Int, reason: String) {
            val idx = id - 1
            if (idx in 0 until candidateCount &&
                picks.none { it.candidateIndex == idx } && picks.size < want)
                picks.add(EditorPick(idx, FeedParser.cleanText(reason).take(160)))
        }
        try {
            val start = cleaned.indexOf('{'); val end = cleaned.lastIndexOf('}')
            if (start >= 0 && end > start) {
                val o = JSONObject(cleaned.substring(start, end + 1))
                val arr = o.optJSONArray("selected") ?: o.optJSONArray("ids")
                    ?: o.optJSONArray("stories")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val item = arr.opt(i)
                        when (item) {
                            is JSONObject -> add(
                                item.optInt("id", item.optInt("index", 0)),
                                item.optString("reason"))
                            is Number -> add(item.toInt(), "")
                            is String -> item.toIntOrNull()?.let { add(it, "") }
                        }
                    }
                }
            }
        } catch (e: Exception) { /* fall through */ }
        if (picks.isEmpty()) {
            try {
                val start = cleaned.indexOf('['); val end = cleaned.lastIndexOf(']')
                if (start >= 0 && end > start) {
                    val arr = JSONArray(cleaned.substring(start, end + 1))
                    for (i in 0 until arr.length()) {
                        val item = arr.opt(i)
                        when (item) {
                            is JSONObject -> add(item.optInt("id", 0),
                                item.optString("reason"))
                            is Number -> add(item.toInt(), "")
                        }
                    }
                }
            } catch (e: Exception) { /* unusable */ }
        }
        return picks
    }
}
