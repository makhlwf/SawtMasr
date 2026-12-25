package com.sawtmasr.app

import org.junit.Assert.*
import org.junit.Test

/** v1.1.0: latest-news ordering, spoken ages, item descriptions, paragraphs,
 *  single-story summary parsing, fuller article extraction. */
class LatestNewsTest {
    private fun story(title: String, link: String, at: Long, desc: String = "") =
        Story(title, desc, link, "مصراوي", "مصر", at)

    @Test fun prepareNewestFirstDedupesAndBlocks() {
        val old = story("البورصة تغلق على ارتفاع", "https://a/1", 1_000)
        val newest = story("الأرصاد تحذر من الأتربة العالقة وانخفاض الرؤية", "https://a/2", 3_000)
        // Same story from another source, slightly older: collapsed away.
        val dupe = Story("الارصاد تحذر من الاتربه العالقه وانخفاض الرؤيه", "",
            "https://b/2", "اليوم السابع", "عاجل", 2_500)
        val blocked = story("حادث على الطريق الصحراوي", "https://a/3", 4_000)
        val undated = story("خبر من غير تاريخ", "https://a/4", 0)
        val out = LatestNewsLogic.prepare(
            listOf(old, dupe, blocked, undated, newest), listOf("حادث"))
        assertEquals(listOf("https://a/2", "https://a/1", "https://a/4"), out.map { it.link })
    }

    @Test fun prepareCapsList() {
        val many = (1..100).map { story("عنوان$it كلمة${it * 7} نص${it * 13} موضوع${it * 29}", "https://a/$it", it.toLong()) }
        assertEquals(60, LatestNewsLogic.prepare(many, emptyList()).size)
        assertEquals(5, LatestNewsLogic.prepare(many, emptyList(), cap = 5).size)
    }

    @Test fun relativeTimeArabic() {
        val now = 1_800_000_000_000L
        fun ago(ms: Long) = LatestNewsLogic.relativeTimeAr(now - ms, now)
        assertEquals("وقت النشر مش معروف", LatestNewsLogic.relativeTimeAr(0, now))
        assertEquals("منذ لحظات", ago(30_000))
        assertEquals("منذ دقيقة", ago(60_000))
        assertEquals("منذ دقيقتين", ago(2 * 60_000))
        assertEquals("منذ 5 دقائق", ago(5 * 60_000))
        assertEquals("منذ 20 دقيقة", ago(20 * 60_000))
        assertEquals("منذ ساعة", ago(3_600_000))
        assertEquals("منذ ساعتين", ago(2 * 3_600_000))
        assertEquals("منذ 3 ساعات", ago(3 * 3_600_000))
        assertEquals("منذ 12 ساعة", ago(12 * 3_600_000))
        assertEquals("منذ يوم", ago(24 * 3_600_000L))
        assertEquals("منذ يومين", ago(48 * 3_600_000L))
        assertEquals("منذ 4 أيام", ago(96 * 3_600_000L))
    }

    @Test fun itemDescriptionIsOneSpokenStop() {
        val now = 1_800_000_000_000L
        val s = story("عنوان الخبر", "https://a/1", now - 20 * 60_000)
        val d = LatestNewsLogic.itemDescription(s, 2, 30, now)
        assertTrue(d.startsWith("خبر 3 من 30: عنوان الخبر."))
        assertTrue(d.contains("المصدر: مصراوي"))
        assertTrue(d.contains("منذ 20 دقيقة"))
    }

    @Test fun paragraphsChunkSentences() {
        assertEquals(emptyList<String>(), LatestNewsLogic.paragraphs("  "))
        assertEquals(listOf("جملة واحدة."), LatestNewsLogic.paragraphs("جملة واحدة."))
        val text = (1..7).joinToString(" ") { "دي الجملة رقم $it في الخبر." }
        val paras = LatestNewsLogic.paragraphs(text)
        assertEquals(3, paras.size) // 3 + 3 + 1 sentences
        assertTrue(paras[0].contains("رقم 1") && paras[0].contains("رقم 3"))
        assertTrue(paras[2].contains("رقم 7"))
    }

    @Test fun parseOneSummaryJsonPlainAndFallback() {
        val s = story("عنوان", "https://a/1", 0, "وصف الخبر من المصدر")
        assertEquals("بحسب مصراوي: ملخص الخبر.",
            Gemini.parseOneSummary("""{"spoken":"بحسب مصراوي: ملخص الخبر."}""", s))
        assertEquals("ملخص نصي عادي",
            Gemini.parseOneSummary("ملخص نصي عادي", s))
        // Broken/empty JSON falls back to title + feed description, never blank.
        val fb = Gemini.parseOneSummary("""{"spoken":""}""", s)
        assertTrue(fb.contains("عنوان") && fb.contains("وصف الخبر"))
        assertTrue(Gemini.parseOneSummary("not json {", s).isNotBlank())
    }

    @Test fun extractFromHtmlHonoursMaxChars() {
        val para = "أعلنت الهيئة العامة للأرصاد الجوية أن البلاد ستشهد موجة حارة اعتبارًا من غد، " +
            "مع ارتفاع درجات الحرارة عن معدلاتها الطبيعية بعدة درجات في أغلب المحافظات المصرية. "
        val html = "<html><body><article>" +
            (1..40).joinToString("") { "<p>$para وده تفصيل رقم $it في الخبر.</p>" } + "</article></body></html>"
        val short = ArticleExtractor.extractFromHtml(html)
        val full = ArticleExtractor.extractFromHtml(html, maxChars = 12_000)
        assertTrue(short.length <= 1800)
        assertTrue(full.length > short.length)
    }
}
