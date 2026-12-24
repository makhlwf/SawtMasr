package com.sawtmasr.app

import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class FeedParserTest {
    @Test fun masrawyFeed() {
        val xml = """<?xml version="1.0"?><rss><channel><item>
            <title>الأرصاد: طقس حار غدًا</title>
            <description>تتوقع الهيئة طقسًا حارًا، وللتفاصيل من هنا</description>
            <link>https://www.masrawy.com/news/1?utm_source=x</link>
            <pubDate>12/23/2026 9:56:14 PM</pubDate></item></channel></rss>"""
        val s = FeedParser.parse(xml, "مصراوي", "مصر")
        assertEquals(1, s.size)
        assertEquals("https://www.masrawy.com/news/1", s[0].link)
        assertFalse(s[0].description.contains("للتفاصيل"))
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Africa/Cairo")).apply { timeInMillis = s[0].publishedAt }
        assertEquals(21, cal.get(Calendar.HOUR_OF_DAY)); assertEquals(23, cal.get(Calendar.DAY_OF_MONTH))
    }
    @Test fun youm7ArabicDateAndBrokenXml() {
        val xml = """<rss><channel><item><title>خبر &nbsp; عاجل &amp; مهم</title>
            <description>وصف الخبر</description><link>https://www.youm7.com/story/1?traffic_source=rss</link>
            <pubDate>الأربعاء، 23 ديسمبر 2026 10:12 م</pubDate></item></channel></rss>"""
        val s = FeedParser.parse(xml, "اليوم السابع", "عاجل")
        assertEquals(1, s.size); assertTrue(s[0].title.contains("عاجل"))
        assertEquals("https://www.youm7.com/story/1", s[0].link)
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Africa/Cairo")).apply { timeInMillis = s[0].publishedAt }
        assertEquals(22, cal.get(Calendar.HOUR_OF_DAY))
    }
    @Test fun rfc822Date() {
        assertTrue(FeedParser.parseDate("Wed, 23 Dec 2026 13:40:50 +0200") > 0)
        assertEquals(0L, FeedParser.parseDate("not a date"))
    }
    @Test fun dedupeArabic() {
        val a = Story("الأرصاد تحذر من الأتربة العالقة وانخفاض الرؤية", "", "https://a/1", "مصراوي", "مصر", 2)
        val b = Story("الارصاد تحذر من الاتربه العالقه وانخفاض الرؤيه", "", "https://b/2", "اليوم السابع", "عاجل", 1)
        val c = Story("البورصة المصرية تغلق على ارتفاع جماعي", "", "https://c/3", "مصراوي", "اقتصاد", 1)
        val out = Dedupe.dedupe(listOf(a, b, c))
        assertEquals(2, out.size); assertEquals("مصراوي", out[0].source)
    }
    @Test fun scriptJsonParse() {
        val stories = listOf(Story("t1", "d1", "https://a/1", "مصراوي", "مصر", 0))
        val chunks = Gemini.parseScript("""{"intro":"أهلاً","stories":[{"index":1,"spoken":"بحسب مصراوي: خبر"}],"outro":"سلام"}""", stories)
        assertEquals(3, chunks.size); assertEquals("https://a/1", chunks[1].link)
    }
    @Test fun ttsStyleNotInTranscript() {
        // Gemini 3.8: style goes in speechMetadata, text is verbatim transcript only.
        val body = Gemini.buildTtsRequest("gemini-3.8-flash-lite-tts", "Charon",
            "warm calm radio presenter", "أهلاً بيك في نشرة صوت مصر.")
        val part = body.getJSONArray("contents").getJSONObject(0)
            .getJSONArray("parts").getJSONObject(0)
        assertEquals("أهلاً بيك في نشرة صوت مصر.", part.getString("text"))
        assertFalse(part.getString("text").contains("warm calm"))
        assertEquals("warm calm radio presenter",
            part.getJSONObject("speechMetadata").getString("style"))
        // Older/manual model: director notes separated by TRANSCRIPT heading.
        val legacy = Gemini.buildTtsRequest("gemini-2.5-flash-preview-tts", "Charon",
            "warm calm radio presenter", "أهلاً بيك.")
        val legacyText = legacy.getJSONArray("contents").getJSONObject(0)
            .getJSONArray("parts").getJSONObject(0).getString("text")
        assertTrue(legacyText.indexOf("warm calm") < legacyText.indexOf("#### TRANSCRIPT"))
        assertTrue(legacyText.endsWith("أهلاً بيك."))
    }
    @Test fun wavHeader() {
        val wav = Gemini.pcmToWav(ByteArray(4800), 24000)
        assertEquals("RIFF", String(wav.copyOfRange(0, 4))); assertEquals(44 + 4800, wav.size)
    }
}

class FeaturesTest {
    @Test fun imageExtraction() {
        val xml = """<rss><channel><item><title>خبر</title><description>وصف</description>
            <link>https://a/1</link><media:thumbnail url="https://img.example/x.jpg"/>
            <pubDate>Wed, 23 Dec 2026 13:40:50 +0200</pubDate></item></channel></rss>"""
        val s = FeedParser.parse(xml, "مصراوي", "مصر")
        assertEquals("https://img.example/x.jpg", s[0].imageUrl)
    }
    @Test fun keywordFilterBlockAndBoost() {
        val a = Story("الأهلي يفوز بالدوري", "", "https://a", "س", "رياضة", 3)
        val b = Story("حادث على الطريق الصحراوي", "", "https://b", "س", "مصر", 2)
        val c = Story("طقس الإسكندرية غدًا", "", "https://c", "س", "مصر", 1)
        val out = KeywordFilter.apply(listOf(a, b, c), listOf("الأهلي"), listOf("حادث"), "الإسكندرية")
        assertEquals(2, out.size)
        assertFalse(out.any { it.title.contains("حادث") })
        assertTrue(out[0].title.contains("الأهلي") || out[0].title.contains("الإسكندرية"))
    }
    @Test fun articleExtractionJsonLd() {
        val body = "قال وزير النقل إن المشروع الجديد سيخدم ملايين المواطنين في القاهرة الكبرى، " +
            "وإن المرحلة الأولى ستنتهي قبل نهاية العام المقبل، مع تشغيل تجريبي خلال أشهر قليلة. " +
            "وأضاف الوزير أن التمويل متوفر بالكامل وأن الشركات المنفذة بدأت العمل فعليًا في عدة مواقع."
        val html = """<html><head><script type="application/ld+json">
            {"@type":"NewsArticle","headline":"x","articleBody":"$body"}</script></head>
            <body><p>قصير</p></body></html>"""
        val out = ArticleExtractor.extractFromHtml(html)
        assertTrue(out.contains("وزير النقل"))
    }
    @Test fun articleExtractionParagraphsAndMeta() {
        val p = "أعلنت الهيئة العامة للأرصاد الجوية أن البلاد ستشهد موجة حارة اعتبارًا من غد، " +
            "مع ارتفاع درجات الحرارة عن معدلاتها الطبيعية بعدة درجات في أغلب المحافظات المصرية."
        val html = "<html><body><article><p>$p</p><p>$p</p></article></body></html>"
        assertTrue(ArticleExtractor.extractFromHtml(html).contains("موجة حارة"))
        val metaOnly = """<html><head><meta property="og:description" content="وصف الخبر من الميتا"></head><body></body></html>"""
        assertEquals("وصف الخبر من الميتا", ArticleExtractor.extractFromHtml(metaOnly))
    }
    @Test fun usageEstimate() {
        assertTrue(UsageEstimate.tokensApprox("أهلاً بيك في نشرة صوت مصر") > 0)
        assertTrue(UsageEstimate.note("gemini-3.1-flash-lite", "x".repeat(3000), "y".repeat(900), 300)
            .contains("دولار"))
    }
    @Test fun builtInProfilesSane() {
        assertTrue(Profiles.builtIn.size >= 4)
        assertTrue(Profiles.builtIn.all { p -> p.sources.all { id -> Sources.presets.any { it.id == id } } })
    }
}
