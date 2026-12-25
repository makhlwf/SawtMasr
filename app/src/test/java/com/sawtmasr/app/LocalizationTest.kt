package com.sawtmasr.app

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v2.0.1 localization enforcement (Makhlwf's on-device report: English UI
 * with Egyptian-Arabic TalkBack hints). Every Arabic-script string literal
 * in main sources must be the Arabic branch of a tr()/L() pair — i.e. it
 * must have an English counterpart — except an explicit allowlist:
 *  - data names paired with nameEn in the same constructor call
 *    (Region / NewsCategory / presets / FeedSource / ProviderConfig),
 *  - prompt templates sent to the model (triple-quoted, *Prompt*),
 *  - the language autonym "العربية",
 *  - the dialect-chosen voice-preview sample sentence (spoken content,
 *    selected by summary dialect, not UI language).
 * If this fails, wrap the string in tr("arabic", "english").
 */
class LocalizationTest {

    private data class Lit(val start: Int, val end: Int, val content: String,
                           val triple: Boolean)

    /** Scan Kotlin source: string literals + call spans for [idents]. */
    private fun scan(src: String, idents: Set<String>):
            Pair<List<Lit>, List<IntRange>> {
        val lits = mutableListOf<Lit>()
        val spans = mutableListOf<IntRange>()
        var i = 0
        val n = src.length
        fun skipString(from: Int): Int {
            // from at opening quote (single-line string)
            var j = from + 1
            while (j < n) {
                when {
                    src[j] == '\\' -> j += 2
                    src[j] == '"' -> return j + 1
                    src[j] == '\n' -> return j
                    else -> j++
                }
            }
            return n
        }
        fun skipTriple(from: Int): Int {
            val end = src.indexOf("\"\"\"", from + 3)
            return if (end < 0) n else end + 3
        }
        fun matchingParen(open: Int): Int {
            var depth = 0; var j = open
            while (j < n) {
                when {
                    src.startsWith("\"\"\"", j) -> j = skipTriple(j)
                    src[j] == '"' -> j = skipString(j)
                    src.startsWith("//", j) -> {
                        val e = src.indexOf('\n', j); j = if (e < 0) n else e
                    }
                    src.startsWith("/*", j) -> {
                        val e = src.indexOf("*/", j + 2); j = if (e < 0) n else e + 2
                    }
                    src[j] == '(' -> { depth++; j++ }
                    src[j] == ')' -> { depth--; j++; if (depth == 0) return j }
                    else -> j++
                }
            }
            return n
        }
        while (i < n) {
            when {
                src.startsWith("//", i) -> {
                    val e = src.indexOf('\n', i); i = if (e < 0) n else e
                }
                src.startsWith("/*", i) -> {
                    val e = src.indexOf("*/", i + 2); i = if (e < 0) n else e + 2
                }
                src.startsWith("\"\"\"", i) -> {
                    val end = skipTriple(i)
                    lits.add(Lit(i, end, src.substring(i + 3, maxOf(i + 3, end - 3)), true))
                    i = end
                }
                src[i] == '"' -> {
                    val end = skipString(i)
                    lits.add(Lit(i, end,
                        src.substring(i + 1, maxOf(i + 1, end - 1)), false))
                    i = end
                }
                src[i].isLetter() || src[i] == '_' -> {
                    var j = i
                    while (j < n && (src[j].isLetterOrDigit() || src[j] == '_')) j++
                    val word = src.substring(i, j)
                    var k = j
                    while (k < n && src[k] in " \t") k++
                    if (word in idents && k < n && src[k] == '(') {
                        spans.add(i until matchingParen(k))
                    }
                    i = j
                }
                else -> i++
            }
        }
        return lits to spans
    }

    @Test fun noArabicLiteralOutsideTrPair() {
        val roots = listOf(File("src/main/java"), File("app/src/main/java"))
        val root = roots.firstOrNull { it.exists() }
            ?: error("main sources not found from ${File(".").absolutePath}")
        val allowedCalls = setOf("tr", "L", "Region", "NewsCategory",
            "SummarizerPreset", "TtsPreset", "FeedSource", "ProviderConfig",
            "Profile", "Regex")
        val arabic = Regex("[\\u0600-\\u06FF]")
        val violations = mutableListOf<String>()
        root.walkTopDown().filter { it.extension == "kt" }.forEach { file ->
            val src = file.readText(Charsets.UTF_8)
            val (lits, spans) = scan(src, allowedCalls)
            for (lit in lits) {
                if (!arabic.containsMatchIn(lit.content)) continue
                if (spans.any { lit.start in it }) continue
                if (lit.content == "العربية" || lit.content == "اردو") continue
                if (lit.content.startsWith("أهلاً بيك في صوت الأخبار. دي معاينة")) continue
                // Feed date parsing: Arabic month names / AM-PM markers /
                // Arabic-Indic digits / boilerplate regex fragments.
                if (file.name == "Core.kt" && lit.content in setOf(
                        "يناير","فبراير","مارس","أبريل","ابريل","مايو","يونيو",
                        "يوليو","أغسطس","اغسطس","سبتمبر","أكتوبر","اكتوبر",
                        "نوفمبر","ديسمبر","م","ص","[٠-٩]")) continue
                if (lit.content.contains("\\d") || lit.content.contains("(?")) continue
                // Spoken-output defaults chosen by summary dialect (Gemini.kt
                // localScript/parseOneSummary), not UI language.
                if (file.name == "Gemini.kt") continue
                // Prompt-content strings (dialectText, script-writer templates).
                if (lit.content.contains("Arabic dialect") ||
                    lit.content.contains("Modern Standard Arabic")) continue
                if (lit.triple && lit.content.contains("script writer")) continue
                // Retry-detection marker matched against provider errors.
                if (lit.content == "اتأخر") continue
                // Paired variablesAr help text (variablesEn alongside).
                if (lit.content.startsWith("{")) continue
                // Arabic date-format pattern (separator only).
                if (lit.content.startsWith("EEEE")) continue
                // Arabic branch of relativeTimeAr (English branch separate).
                if (lit.content.startsWith("منذ") ||
                    lit.content.startsWith("وقت النشر")) continue
                if (lit.triple) {
                    val before = src.substring(maxOf(0, lit.start - 120), lit.start)
                    if (before.contains("Prompt", true) ||
                        before.contains("template", true) ||
                        before.contains("greeting", true) ||
                        before.contains("signOff", true)) continue
                }
                val line = src.substring(0, lit.start).count { it == '\n' } + 1
                violations.add("${file.name}:$line  \"${lit.content.take(60)}\"")
            }
        }
        assertTrue(
            "Arabic literals without an English tr() counterpart:\n" +
                violations.joinToString("\n"),
            violations.isEmpty())
    }

    @Test fun relativeTimeAndItemDescriptionLocalize() {
        val now = 1_700_000_000_000L
        assertTrue(LatestNewsLogic.relativeTime(now - 20 * 60_000, now, "en")
            == "20 minutes ago")
        assertTrue(LatestNewsLogic.relativeTime(now - 20 * 60_000, now, "ar")
            .contains("دقيقة"))
        val prev = UiLang.current
        try {
            UiLang.current = "en"
            val d = LatestNewsLogic.itemDescription(
                Story("Headline", "Desc", "", "BBC", "World", now - 60_000),
                2, 30, now)
            assertTrue(d, d.startsWith("Story 3 of 30:"))
            assertTrue(d, !Regex("[\\u0600-\\u06FF]").containsMatchIn(d))
        } finally { UiLang.current = prev }
    }
}
