package com.sawtmasr.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NewsMergeTest {

    private fun story(title: String, minutesAgo: Long, source: String = "مصراوي") =
        Story(title, "", "https://example.com/$title", source, "مصر",
            System.currentTimeMillis() - minutesAgo * 60_000)

    @Test fun newestFirst() {
        val merged = NewsRepository.merge(listOf(
            story("خبر قديم", 300), story("خبر جديد", 5), story("خبر متوسط", 60)))
        assertEquals("خبر جديد", merged.first().title)
        assertTrue(merged.indexOfFirst { it.title == "خبر قديم" } > 0)
    }

    @Test fun dropsTheSameStoryFromTwoOutlets() {
        val merged = NewsRepository.merge(listOf(
            story("ارتفاع أسعار الذهب في مصر اليوم", 10, "مصراوي"),
            story("ارتفاع اسعار الذهب في مصر اليوم", 20, "اليوم السابع")))
        assertEquals(1, merged.size)
    }

    @Test fun keepsUnrelatedStories() {
        val merged = NewsRepository.merge(listOf(
            story("الأهلي يفوز على الزمالك", 10),
            story("افتتاح محطة مترو جديدة", 20)))
        assertEquals(2, merged.size)
    }

    @Test fun unknownDatesGoLast() {
        val undated = Story("خبر من غير تاريخ", "", "https://example.com/x", "مصدر", "مصر", 0)
        val merged = NewsRepository.merge(listOf(undated, story("خبر بتاريخ", 30)))
        assertEquals("خبر بتاريخ", merged.first().title)
        assertEquals("خبر من غير تاريخ", merged.last().title)
    }

    @Test fun capsTheList() {
        val many = (1..120).map { story("خبر رقم $it عن قسم$it", it.toLong()) }
        assertEquals(NewsRepository.MAX_ITEMS, NewsRepository.merge(many).size)
    }
}
