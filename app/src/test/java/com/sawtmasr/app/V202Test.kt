package com.sawtmasr.app

import org.junit.Assert.*
import org.junit.Test

/** v2.0.2: device-voice logic, HTML cleaning, editorial selection. */
class DeviceVoiceLogicTest {
    private fun v(name: String, tag: String, network: Boolean, quality: Int = 300) =
        DeviceVoiceInfo(name, tag, tag.substringBefore('-'), network, quality)

    @Test fun offlinePreferredOverNetworkDefault() {
        val voices = listOf(
            v("ar-eg-network", "ar-EG", network = true, quality = 500),
            v("ar-offline", "ar", network = false, quality = 200))
        val picked = DeviceVoiceLogic.pick(voices, "", "ar-EG", "ar")
        assertEquals("ar-offline", picked?.name)
    }

    @Test fun exactLocaleOfflineBeatsLanguageOffline() {
        val voices = listOf(
            v("ar-offline", "ar", network = false, quality = 500),
            v("ar-eg-offline", "ar-EG", network = false, quality = 100))
        assertEquals("ar-eg-offline",
            DeviceVoiceLogic.pick(voices, "", "ar-EG", "ar")?.name)
    }

    @Test fun explicitVoiceWinsEvenIfNetwork() {
        val voices = listOf(
            v("ar-eg-network", "ar-EG", network = true),
            v("ar-offline", "ar", network = false))
        assertEquals("ar-eg-network",
            DeviceVoiceLogic.pick(voices, "ar-eg-network", "ar-EG", "ar")?.name)
        // Retry path: offlineOnly ignores the explicit network voice.
        assertEquals("ar-offline",
            DeviceVoiceLogic.pick(voices, "ar-eg-network", "ar-EG", "ar",
                offlineOnly = true)?.name)
    }

    @Test fun localeChainOrder() {
        assertEquals(listOf("ar-EG", "ar", ""), DeviceVoiceLogic.localeChain("ar-EG"))
        assertEquals(listOf("ar", ""), DeviceVoiceLogic.localeChain("ar"))
        assertEquals(listOf("en-US", "en", ""), DeviceVoiceLogic.localeChain("en-US"))
    }

    @Test fun errorNamesAndMessages() {
        // Real TextToSpeech constants: -7 timeout, -4 service.
        assertEquals("ERROR_NETWORK_TIMEOUT", DeviceVoiceLogic.errorName(-7))
        assertEquals("ERROR_SERVICE", DeviceVoiceLogic.errorName(-4))
        assertEquals("ERROR_NOT_INSTALLED_YET", DeviceVoiceLogic.errorName(-9))
        assertTrue(DeviceVoiceLogic.isRetryable(-7))
        assertTrue(DeviceVoiceLogic.isRetryable(-4))
        val prev = UiLang.current
        try {
            UiLang.current = "en"
            val msg = DeviceVoiceLogic.errorMessage(-7, true, "العربية", "Arabic")
            assertTrue(msg.contains("download the offline Arabic voice", true))
            assertFalse(msg.contains("-7"))
            assertFalse(Regex("[\\u0600-\\u06FF]").containsMatchIn(msg))
        } finally { UiLang.current = prev }
    }

    @Test fun splitTextUnderMax() {
        val text = (1..40).joinToString(" ") {
            "This is sentence number $it with some extra words in it."
        }
        val parts = DeviceVoiceLogic.splitText(text, 200)
        assertTrue(parts.size > 1)
        assertTrue(parts.all { it.length <= 200 })
        assertEquals(text.replace(Regex("\\s+"), " "),
            parts.joinToString(" ").replace(Regex("\\s+"), " "))
        val longWord = "x".repeat(500)
        assertTrue(DeviceVoiceLogic.splitText(longWord, 200).all { it.length <= 200 })
    }

    @Test fun concatWav() {
        fun wav(pcm: ByteArray): ByteArray {
            val out = ByteArray(44 + pcm.size)
            fun put32(off: Int, v: Int) {
                out[off] = (v and 0xFF).toByte()
                out[off + 1] = ((v shr 8) and 0xFF).toByte()
                out[off + 2] = ((v shr 16) and 0xFF).toByte()
                out[off + 3] = ((v shr 24) and 0xFF).toByte()
            }
            "RIFF".toByteArray().copyInto(out, 0); put32(4, 36 + pcm.size)
            "WAVE".toByteArray().copyInto(out, 8)
            "fmt ".toByteArray().copyInto(out, 12); put32(16, 16)
            "data".toByteArray().copyInto(out, 36); put32(40, pcm.size)
            pcm.copyInto(out, 44)
            return out
        }
        val combined = DeviceVoiceLogic.concatWav(
            listOf(wav(ByteArray(100) { 1 }), wav(ByteArray(50) { 2 })))!!
        assertEquals(44 + 150, combined.size)
        assertNull(DeviceVoiceLogic.concatWav(listOf(byteArrayOf(1, 2, 3),
            wav(ByteArray(10)))))
    }
}

class CleanTextTest {
    private fun assertClean(out: String) {
        assertFalse(out, out.contains("<a"))
        assertFalse(out, out.contains("href="))
        assertFalse(out, out.contains("&lt;"))
        assertFalse(out, out.contains("&gt;"))
        assertFalse(out, out.contains("http"))
    }

    @Test fun googleNewsEscapedAnchorList() {
        val xml = """<rss><channel><item>
            <title>الأرصاد تحذر من موجة حارة - مصراوي</title>
            <link>https://news.google.com/rss/articles/xyz</link>
            <description>&lt;ol&gt;&lt;li&gt;&lt;a href="https://www.masrawy.com/news/1" target="_blank"&gt;الأرصاد تحذر من موجة حارة&lt;/a&gt;&amp;nbsp;&amp;nbsp;&lt;font color="#6f6f6f"&gt;مصراوي&lt;/font&gt;&lt;/li&gt;&lt;li&gt;&lt;a href="https://example.com/2"&gt;خبر مرتبط آخر&lt;/a&gt;&amp;nbsp;&lt;font&gt;اليوم السابع&lt;/font&gt;&lt;/li&gt;&lt;/ol&gt;</description>
            <source url="https://www.masrawy.com">مصراوي</source>
            <pubDate>Fri, 25 Dec 2026 03:00:00 GMT</pubDate></item></channel></rss>"""
        val s = FeedParser.parse(xml, "أخبار جوجل — مصر", "مصر")
        assertEquals(1, s.size)
        assertEquals("الأرصاد تحذر من موجة حارة", s[0].title)
        assertEquals("مصراوي", s[0].source)
        // Link-list description dropped entirely.
        assertEquals("", s[0].description)
        assertClean(s[0].title + s[0].description)
    }

    @Test fun doubleEscapedHtml() {
        val out = FeedParser.cleanText(
            "&amp;lt;p&amp;gt;قال الوزير &amp;quot;المشروع جاهز&amp;quot;&amp;lt;/p&amp;gt;")
        assertClean(out)
        assertTrue(out.contains("قال الوزير"))
        assertFalse(out.contains("<p>"))
    }

    @Test fun cdataWithMarkupAndScriptStyle() {
        val out = FeedParser.cleanText(
            "<![CDATA[<p>فقرة أولى مهمة.</p><script>alert('x')</script>" +
                "<style>.a{color:red}</style><p>فقرة ثانية.</p>]]>")
        assertClean(out)
        assertFalse(out.contains("alert"))
        assertFalse(out.contains("color"))
        assertTrue(out.contains("فقرة أولى"))
        assertTrue(out.contains("\n"))
    }

    @Test fun entitiesInArabicText() {
        val out = FeedParser.cleanText(
            "السعر &lt; 100 جنيه &amp; الخصم &#37;10&nbsp;اليوم &#x627;لآن")
        assertTrue(out.contains("السعر"))
        assertTrue(out.contains("100"))
        assertFalse(out.contains("&lt;"))
        assertFalse(out.contains("&amp;"))
        assertFalse(out.contains("&nbsp;"))
    }

    @Test fun legitimatePunctuationUntouched() {
        assertEquals("النتيجة 5 > 3 لصالح الأهلي، والجمهور قال <3",
            FeedParser.cleanText("النتيجة 5 > 3 لصالح الأهلي، والجمهور قال <3"))
        assertEquals("Prices rose 2.5% — markets & banks reacted.",
            FeedParser.cleanText("Prices rose 2.5% — markets &amp; banks reacted."))
    }

    @Test fun bareUrlsRemovedParagraphsKept() {
        val out = FeedParser.cleanText(
            "<p>أعلنت الحكومة القرار اليوم.</p><p>التفاصيل على https://example.com/news/123 و www.example.com</p>")
        assertClean(out)
        assertTrue(out.contains("أعلنت الحكومة"))
        assertTrue(out.contains("\n"))
    }
}

class EditorialLogicTest {
    private val now = 1_700_000_000_000L
    private fun story(title: String, desc: String = "", source: String = "مصدر",
                      category: String = "عام", ageH: Long = 1, link: String = "") =
        Story(title, desc, link.ifBlank { "https://x/${title.hashCode()}" },
            source, category, now - ageH * 3_600_000)

    @Test fun clusterCountsSources() {
        val stories = listOf(
            story("الحكومة تعلن خطة اقتصادية جديدة لدعم الصناعة", "وصف قصير", "مصراوي"),
            story("الحكومة تعلن خطة اقتصادية جديدة لدعم الصناعة المحلية",
                "وصف أطول وأغنى بالتفاصيل عن الخطة الاقتصادية الجديدة", "اليوم السابع"),
            story("الأهلي يفوز بالدوري", "", "يلا كورة", "رياضة"))
        val c = EditorialLogic.cluster(stories)
        assertEquals(2, c.size)
        assertEquals(2, c[0].sourceCount)
        assertTrue(c[0].story.description.contains("أغنى"))
    }

    @Test fun heuristicJunkRanksLast() {
        val important = Candidate(story(
            "البنك المركزي يخفض الفائدة لدعم النمو الاقتصادي",
            "قرار مهم يؤثر على القروض والأسعار في البلاد كلها خلال الشهور المقبلة.",
            "رويترز", "اقتصاد", ageH = 2), 4, listOf("رويترز"))
        val junk = Candidate(story(
            "لن تصدق ما فعله هذا النجم على السجادة الحمراء!",
            "أخبار المشاهير وحظك اليوم والأبراج", "موقع ترفيه", "ترفيه", ageH = 0),
            1, listOf("موقع ترفيه"))
        val weather = Candidate(story(
            "حالة الطقس ودرجات الحرارة المتوقعة غدًا", "", "الأرصاد", "طقس", ageH = 0),
            1, listOf("الأرصاد"))
        val ranked = EditorialLogic.heuristicRank(
            listOf(junk, weather, important), 3, emptyList(), "",
            emptyMap(), now, "balanced", true)
        assertEquals(important.story.title, ranked[0].story.title)
        assertEquals(junk.story.title, ranked.last().story.title)
    }

    @Test fun heuristicFollowBoostAndDiversity() {
        val a = Candidate(story("خبر اقتصاد أول عن البورصة والأسهم", "نص", "س1", "اقتصاد"), 1, listOf("س1"))
        val b = Candidate(story("خبر اقتصاد ثان عن البورصة والأسهم أيضًا", "نص", "س1", "اقتصاد"), 1, listOf("س1"))
        val c = Candidate(story("الأهلي يستعد لمباراة القمة", "نص", "س2", "رياضة"), 1, listOf("س2"))
        val ranked = EditorialLogic.heuristicRank(listOf(a, b, c), 2,
            listOf("الأهلي"), "", emptyMap(), now, "balanced", true)
        assertTrue(ranked.any { it.story.title.contains("الأهلي") })
    }

    @Test fun parseEditorResponseValidAndGarbage() {
        val picks = EditorialLogic.parseEditorResponse(
            """{"selected":[{"id":3,"reason":"يهم المستمع"},{"id":1,"reason":"عاجل"}]}""",
            candidateCount = 5, want = 2)
        assertEquals(listOf(2, 0), picks.map { it.candidateIndex })
        assertEquals("يهم المستمع", picks[0].reason)
        // Unknown ids + duplicates dropped, fences tolerated.
        val messy = EditorialLogic.parseEditorResponse(
            "```json\n{\"selected\":[{\"id\":99},{\"id\":2},{\"id\":2}]}\n```",
            candidateCount = 5, want = 3)
        assertEquals(listOf(1), messy.map { it.candidateIndex })
        assertTrue(EditorialLogic.parseEditorResponse(
            "sorry, no idea", 5, 2).isEmpty())
        assertEquals(listOf(0, 2), EditorialLogic.parseEditorResponse(
            "{\"ids\":[1,3]}", 5, 2).map { it.candidateIndex })
    }

    @Test fun editorPromptCarriesInterests() {
        val candidates = listOf(Candidate(
            story("خبر مهم عن الاقتصاد", "ملخص قصير"), 2, listOf("أ", "ب")))
        val prompt = EditorialLogic.editorPrompt("", mapOf(
            "region" to "ليبيا", "interests" to "اقتصاد وتكنولوجيا، من غير مشاهير",
            "count" to "5", "categories" to "اقتصاد", "follow" to "-",
            "block" to "-", "strictness" to "strict"), candidates, now)
        assertTrue(prompt.contains("اقتصاد وتكنولوجيا"))
        assertTrue(prompt.contains("خبر مهم عن الاقتصاد"))
        assertTrue(prompt.contains("\"selected\""))
        assertTrue(prompt.contains("carried by 2"))
    }

    @Test fun poolSizeCaps() {
        assertEquals(50, EditorialLogic.poolSize(10, 5))
        assertEquals(80, EditorialLogic.poolSize(20, 10))
        assertEquals(10, EditorialLogic.poolSize(10, 1))
    }
}

class CatalogTest {
    @Test fun uniqueIdsAndUrls() {
        val ids = Sources.presets.map { it.id }
        val urls = Sources.presets.map { it.url.trimEnd('/') }
        assertEquals(ids.size, ids.toSet().size)
        assertEquals(urls.size, urls.toSet().size)
        assertTrue("catalog should be large", Sources.presets.size >= 150)
    }
    @Test fun existingIdsStable() {
        val ids = Sources.presets.map { it.id }.toSet()
        listOf("masrawy_egypt", "masrawy_economy", "almasry", "bbc_arabic",
            "aljazeera", "hespress", "bbc_world", "dawn_pk").forEach {
            assertTrue("missing $it", it in ids)
        }
    }
    @Test fun everyArabCountryCoveredOrGoogleNews() {
        val countries = Sources.presets.map { it.feedCountry }.toSet()
        // Kuwait + Comoros have no working RSS (verified 2026-12-25);
        // their Google News editions cover them.
        listOf("EG","LY","SA","AE","QA","OM","BH","JO","PS","LB","SY","IQ",
            "YE","SD","MA","DZ","TN","MR","SO","DJ").forEach {
            assertTrue("no sources for $it", it in countries)
        }
    }
    @Test fun defaultsAreFewPerCountry() {
        val byCountry = Sources.presets.filter { it.defaultOn }
            .groupBy { it.feedCountry }
        byCountry.forEach { (c, list) ->
            assertTrue("$c has ${list.size} defaults", list.size <= 3)
        }
    }
}
