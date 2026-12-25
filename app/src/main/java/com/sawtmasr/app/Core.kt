package com.sawtmasr.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.preferences.SharedPreferencesMigration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

data class Story(
    val title: String, val description: String, val link: String,
    val source: String, val category: String, val publishedAt: Long, // epoch ms, 0 = unknown
    val imageUrl: String = ""
)

/** Defense in depth: clean every text field (cached/history items too). */
fun Story.cleaned(): Story = copy(
    title = FeedParser.cleanText(title),
    description = FeedParser.dropLinkListDescription(
        FeedParser.cleanText(title), FeedParser.cleanText(description)),
    source = FeedParser.cleanText(source),
    category = FeedParser.cleanText(category))

data class FeedSource(val id: String, val name: String, val category: String, val url: String, val defaultOn: Boolean, val group: String = "",
                      val nameEn: String = "", val categoryEn: String = "",
                      /** ISO country code (EG, LY, SA…); blank = general/world. */
                      val country: String = "",
                      /** Feed language code (ar, en, fr…); blank = derive from group. */
                      val lang: String = "") {
    val feedLang: String get() = lang.ifBlank {
        when (group) { "eg", "ar" -> "ar"; "en" -> "en"; else -> "" } }
    val feedCountry: String get() = country.ifBlank {
        if (group == "eg") "EG" else "" }
    /** Source name in the current UI language (proper names transliterated). */
    val displayName: String get() = tr(name, nameEn.ifBlank { name })
    /** Category/group label in the current UI language. */
    val displayCategory: String get() = tr(category, categoryEn.ifBlank { category })
}

object Sources {
    /**
     * Built-in catalog. Every feed here was live-tested on 2026-12-25
     * (HTTP 200, parseable, fresh items — see FEED_TEST.md). Feeds that
     * failed (403/404/dead: Al Arabiya, France 24, Euronews Arabic,
     * Monte Carlo, TRT Arabi, Al Mayadeen, Sabq, Youm7 — its RSS now
     * redirects to HTML, Al-Ahram, El Watan, Cairo24, Shorouk, ESPN…)
     * are deliberately NOT shipped; users can add any of them as a custom
     * source if they come back. v2.0.2: 163 feeds, grouped by country
     * (country + lang tags); region top sources default on for NEW
     * installs only — migrateCatalog202() pins them off for existing
     * installs so their enabled set is preserved exactly.
     */
    val presets = listOf(
        // ---- Egypt (original defaults preserved; Youm7 removed: RSS dead 2026-12-25) ----
        FeedSource("masrawy_egypt", "مصراوي — أخبار مصر", "مصر", "https://www.masrawy.com/rss/feed/35", true, "eg", nameEn = "Masrawy — Egypt news", categoryEn = "Egypt"),
        FeedSource("masrawy_economy", "مصراوي — اقتصاد", "اقتصاد", "https://www.masrawy.com/rss/feed/206", true, "eg", nameEn = "Masrawy — Economy", categoryEn = "Economy"),
        FeedSource("almasry", "المصري اليوم — أخبار", "مصر", "https://www.almasryalyoum.com/rss/rssfeeds", false, "eg", nameEn = "Al-Masry Al-Youm — News", categoryEn = "Egypt"),
        FeedSource("masrawy_world", "مصراوي — عرب وعالم", "العالم", "https://www.masrawy.com/rss/feed/202", false, "eg", nameEn = "Masrawy — Arab & World", categoryEn = "World"),
        FeedSource("gnews_egypt", "أخبار جوجل — مصر", "مصر", "https://news.google.com/rss?hl=ar&gl=EG&ceid=EG:ar", false, "eg", nameEn = "Google News — Egypt", categoryEn = "Egypt"),
        FeedSource("gnews_sports", "أخبار جوجل — رياضة مصر", "رياضة", "https://news.google.com/rss/headlines/section/topic/SPORTS?hl=ar&gl=EG&ceid=EG:ar", false, "eg", nameEn = "Google News — Egypt Sport", categoryEn = "Sport"),
        FeedSource("gnews_business", "أخبار جوجل — اقتصاد مصر", "اقتصاد", "https://news.google.com/rss/headlines/section/topic/BUSINESS?hl=ar&gl=EG&ceid=EG:ar", false, "eg", nameEn = "Google News — Egypt Economy", categoryEn = "Economy"),
        // ---- Arabic general / country ----
        FeedSource("bbc_arabic", "بي بي سي عربي", "العالم", "https://feeds.bbci.co.uk/arabic/rss.xml", false, "ar", nameEn = "BBC Arabic", categoryEn = "World"),
        FeedSource("dw_arabic", "دويتشه فيله عربي", "العالم", "https://rss.dw.com/xml/rss-ar-all", false, "ar", nameEn = "DW Arabic", categoryEn = "World"),
        FeedSource("sky_arabic", "سكاي نيوز عربية", "العالم", "https://www.skynewsarabia.com/rss", false, "ar", nameEn = "Sky News Arabia", categoryEn = "World"),
        FeedSource("aljazeera", "الجزيرة نت — العالم", "العالم", "https://www.aljazeera.net/aljazeerarss/a7c186be-1baa-4bd4-9d80-a84db769f779/73d0e1b4-532f-45ef-b135-bfdff8b8cab9", false, "ar", nameEn = "Al Jazeera Net — World", categoryEn = "World"),
        FeedSource("rt_arabic", "RT عربي", "العالم", "https://arabic.rt.com/rss/", false, "ar", nameEn = "RT Arabic", categoryEn = "World"),
        FeedSource("anadolu_arabic", "الأناضول عربي", "العالم", "https://www.aa.com.tr/ar/rss/default?cat=guncel", false, "ar", nameEn = "Anadolu Arabic", categoryEn = "World"),
        FeedSource("aawsat", "الشرق الأوسط", "العالم", "https://aawsat.com/feed", false, "ar", nameEn = "Asharq Al-Awsat", categoryEn = "World"),
        FeedSource("annahar", "النهار — لبنان", "لبنان", "https://www.annahar.com/rss", false, "ar", nameEn = "An-Nahar — Lebanon", categoryEn = "Lebanon", country = "LB", lang = "ar"),
        FeedSource("sana", "سانا — سوريا", "سوريا", "https://sana.sy/?feed=rss2", false, "ar", nameEn = "SANA — Syria", categoryEn = "Syria", country = "SY", lang = "ar"),
        FeedSource("hespress", "هسبريس — المغرب", "المغرب", "https://www.hespress.com/feed", false, "ar", nameEn = "Hespress — Morocco", categoryEn = "Morocco", country = "MA", lang = "ar"),
        FeedSource("mosaique", "موزاييك — تونس", "تونس", "https://www.mosaiquefm.net/ar/rss", false, "ar", nameEn = "Mosaique FM — Tunisia", categoryEn = "Tunisia", country = "TN", lang = "ar"),
        FeedSource("ennahar", "النهار — الجزائر", "الجزائر", "https://www.ennaharonline.com/feed/", false, "ar", nameEn = "Ennahar — Algeria", categoryEn = "Algeria", country = "DZ", lang = "ar"),
        // ---- English ----
        FeedSource("bbc_world", "BBC World", "World", "https://feeds.bbci.co.uk/news/world/rss.xml", false, "en"),
        FeedSource("bbc_top", "BBC Top Stories", "World", "https://feeds.bbci.co.uk/news/rss.xml", false, "en"),
        FeedSource("guardian_world", "The Guardian — World", "World", "https://www.theguardian.com/world/rss", false, "en"),
        FeedSource("npr", "NPR News", "أمريكا", "https://feeds.npr.org/1001/rss.xml", false, "en", nameEn = "NPR News", categoryEn = "USA", country = "US", lang = "en"),
        FeedSource("aljazeera_en", "Al Jazeera English", "World", "https://www.aljazeera.com/xml/rss/all.xml", false, "en"),
        FeedSource("dw_en", "DW English", "World", "https://rss.dw.com/xml/rss-en-all", false, "en"),
        FeedSource("sky_uk", "Sky News UK", "بريطانيا", "https://feeds.skynews.com/feeds/rss/world.xml", false, "en", nameEn = "Sky News UK", categoryEn = "UK", country = "GB", lang = "en"),
        FeedSource("abc_au", "ABC News Australia", "أستراليا", "https://www.abc.net.au/news/feed/51120/rss.xml", false, "en", nameEn = "ABC News Australia", categoryEn = "Australia", country = "AU", lang = "en"),
        FeedSource("cbc_ca", "CBC Canada", "كندا", "https://www.cbc.ca/webfeed/rss/rss-topstories", false, "en", nameEn = "CBC Canada", categoryEn = "Canada", country = "CA", lang = "en"),
        FeedSource("toi_in", "Times of India", "الهند", "https://timesofindia.indiatimes.com/rssfeedstopstories.cms", false, "en", nameEn = "Times of India", categoryEn = "India", country = "IN", lang = "en"),
        FeedSource("hindu_in", "The Hindu", "الهند", "https://www.thehindu.com/news/national/feeder/default.rss", false, "en", nameEn = "The Hindu", categoryEn = "India", country = "IN", lang = "en"),
        FeedSource("dawn_pk", "Dawn Pakistan", "باكستان", "https://www.dawn.com/feeds/home", false, "en", nameEn = "Dawn Pakistan", categoryEn = "Pakistan", country = "PK", lang = "en"),
        FeedSource("japantimes", "Japan Times", "آسيا", "https://www.japantimes.co.jp/feed/", false, "en", nameEn = "Japan Times", categoryEn = "Asia", country = "JP", lang = "en"),
        FeedSource("nyt_world", "NYT World", "World", "https://rss.nytimes.com/services/xml/rss/nyt/World.xml", false, "en"),
        FeedSource("wapo_world", "Washington Post — World", "World", "https://feeds.washingtonpost.com/rss/world", false, "en"),
        FeedSource("bbc_business", "BBC Business", "Business", "https://feeds.bbci.co.uk/news/business/rss.xml", false, "en"),
        FeedSource("bbc_tech", "BBC Technology", "Technology", "https://feeds.bbci.co.uk/news/technology/rss.xml", false, "en"),
        FeedSource("bbc_sport", "BBC Sport", "Sport", "https://feeds.bbci.co.uk/sport/rss.xml", false, "en"),
        FeedSource("verge", "The Verge", "Technology", "https://www.theverge.com/rss/index.xml", false, "en"),
        FeedSource("arstechnica", "Ars Technica", "Technology", "https://feeds.arstechnica.com/arstechnica/index", false, "en"),
        // ---- v2.0.2 expansion: per-country, every feed live-verified 2026-12-25 (FEED_TEST.md).
        // Kuwait & Comoros: no working RSS found — Google News edition covers them.
        // France: native feeds unreachable from the build network (proxy), not shipped unverified.
        FeedSource("cairo24", "القاهرة 24", "مصر", "https://www.cairo24.com/rss.aspx", true, "eg", nameEn = "Cairo24", categoryEn = "Egypt", country = "EG", lang = "ar"),
        FeedSource("sada_elbalad", "صدى البلد", "مصر", "https://www.elbalad.news/rss.aspx", false, "eg", nameEn = "Sada El Balad", categoryEn = "Egypt", country = "EG", lang = "ar"),
        FeedSource("vetogate", "فيتو", "مصر", "https://www.vetogate.com/rss", false, "eg", nameEn = "Veto Gate", categoryEn = "Egypt", country = "EG", lang = "ar"),
        FeedSource("alborsa", "البورصة", "اقتصاد", "https://alborsaanews.com/feed", false, "eg", nameEn = "Al Borsa", categoryEn = "Economy", country = "EG", lang = "ar"),
        FeedSource("egypt_independent", "Egypt Independent", "مصر", "https://www.egyptindependent.com/feed/", false, "eg", nameEn = "Egypt Independent", categoryEn = "Egypt", country = "EG", lang = "en"),
        FeedSource("dailynews_egypt", "Daily News Egypt", "مصر", "https://dailynewsegypt.com/feed/", false, "eg", nameEn = "Daily News Egypt", categoryEn = "Egypt", country = "EG", lang = "en"),
        FeedSource("lana", "وكالة الأنباء الليبية", "ليبيا", "https://lana.gov.ly/rss/ar/", true, "ar", nameEn = "Libyan News Agency (LANA)", categoryEn = "Libya", country = "LY", lang = "ar"),
        FeedSource("libya_alahrar", "ليبيا الأحرار", "ليبيا", "https://libyaalahrar.tv/feed/", true, "ar", nameEn = "Libya Alahrar", categoryEn = "Libya", country = "LY", lang = "ar"),
        FeedSource("libya_herald", "Libya Herald", "ليبيا", "https://libyaherald.com/feed/", false, "ar", nameEn = "Libya Herald", categoryEn = "Libya", country = "LY", lang = "en"),
        FeedSource("address_libya", "العنوان ليبيا", "ليبيا", "https://addresslibya.com/feed/", false, "ar", nameEn = "Address Libya", categoryEn = "Libya", country = "LY", lang = "ar"),
        FeedSource("dabanga_ar", "راديو دبنقا", "السودان", "https://www.dabangasudan.org/ar/feed", true, "ar", nameEn = "Radio Dabanga", categoryEn = "Sudan", country = "SD", lang = "ar"),
        FeedSource("sudafax", "سودافاكس", "السودان", "https://sudafax.com/feed/", false, "ar", nameEn = "Sudafax", categoryEn = "Sudan", country = "SD", lang = "ar"),
        FeedSource("dabanga_en", "Radio Dabanga (English)", "السودان", "https://www.dabangasudan.org/en/feed", false, "ar", nameEn = "Radio Dabanga (English)", categoryEn = "Sudan", country = "SD", lang = "en"),
        FeedSource("al3omk", "العمق المغربي", "المغرب", "https://al3omk.com/feed", true, "ar", nameEn = "Al3omk", categoryEn = "Morocco", country = "MA", lang = "ar"),
        FeedSource("lakome", "لكم", "المغرب", "https://lakome2.com/feed/", false, "ar", nameEn = "Lakome", categoryEn = "Morocco", country = "MA", lang = "ar"),
        FeedSource("aujourdhui_ma", "Aujourd'hui Le Maroc", "المغرب", "https://aujourdhui.ma/feed", false, "ar", nameEn = "Aujourd'hui Le Maroc", categoryEn = "Morocco", country = "MA", lang = "fr"),
        FeedSource("echourouk", "الشروق أونلاين", "الجزائر", "https://www.echoroukonline.com/feed", true, "ar", nameEn = "Echourouk", categoryEn = "Algeria", country = "DZ", lang = "ar"),
        FeedSource("algerie360", "Algérie360", "الجزائر", "https://www.algerie360.com/feed/", false, "ar", nameEn = "Algérie360", categoryEn = "Algeria", country = "DZ", lang = "fr"),
        FeedSource("tsa_dz", "TSA Algérie", "الجزائر", "https://www.tsa-algerie.com/feed/", false, "ar", nameEn = "TSA Algérie", categoryEn = "Algeria", country = "DZ", lang = "fr"),
        FeedSource("assabah_tn", "الصباح — تونس", "تونس", "https://assabahnews.tn/feed/", true, "ar", nameEn = "Assabah News — Tunisia", categoryEn = "Tunisia", country = "TN", lang = "ar"),
        FeedSource("kapitalis", "Kapitalis", "تونس", "https://kapitalis.com/tunisie/feed/", false, "ar", nameEn = "Kapitalis", categoryEn = "Tunisia", country = "TN", lang = "fr"),
        FeedSource("businessnews_tn", "Business News — تونس", "اقتصاد", "https://www.businessnews.com.tn/feed", false, "ar", nameEn = "Business News — Tunisia", categoryEn = "Economy", country = "TN", lang = "fr"),
        FeedSource("lapresse_tn", "La Presse — تونس", "تونس", "https://lapresse.tn/feed/", false, "ar", nameEn = "La Presse — Tunisia", categoryEn = "Tunisia", country = "TN", lang = "fr"),
        FeedSource("tawary", "Tawary — موريتانيا", "موريتانيا", "https://tawary.com/feed/", true, "ar", nameEn = "Tawary — Mauritania", categoryEn = "Mauritania", country = "MR", lang = "ar"),
        FeedSource("asharq_news", "الشرق للأخبار", "السعودية", "https://www.asharq.com/rss.xml", true, "ar", nameEn = "Asharq News", categoryEn = "Saudi Arabia", country = "SA", lang = "ar"),
        FeedSource("arabnews", "Arab News", "السعودية", "https://www.arabnews.com/rss.xml", false, "ar", nameEn = "Arab News", categoryEn = "Saudi Arabia", country = "SA", lang = "en"),
        FeedSource("gulfnews", "Gulf News", "الإمارات", "https://gulfnews.com/stories.rss", true, "ar", nameEn = "Gulf News", categoryEn = "UAE", country = "AE", lang = "en"),
        FeedSource("dohanews", "Doha News", "قطر", "https://dohanews.co/feed/", true, "ar", nameEn = "Doha News", categoryEn = "Qatar", country = "QA", lang = "en"),
        FeedSource("timesofoman", "Times of Oman", "عُمان", "https://timesofoman.com/feed", true, "ar", nameEn = "Times of Oman", categoryEn = "Oman", country = "OM", lang = "en"),
        FeedSource("albilad", "البلاد — البحرين", "البحرين", "https://www.albiladpress.com/rss", true, "ar", nameEn = "Al Bilad — Bahrain", categoryEn = "Bahrain", country = "BH", lang = "ar"),
        FeedSource("dtnews_bh", "DT News — البحرين", "البحرين", "https://www.newsofbahrain.com/rss/en.xml", false, "ar", nameEn = "DT News — Bahrain", categoryEn = "Bahrain", country = "BH", lang = "en"),
        FeedSource("adenalghad", "عدن الغد", "اليمن", "https://www.adngad.net/feed", true, "ar", nameEn = "Aden Al Ghad", categoryEn = "Yemen", country = "YE", lang = "ar"),
        FeedSource("yemenmonitor", "يمن مونيتور", "اليمن", "https://www.yemenmonitor.com/feed/", false, "ar", nameEn = "Yemen Monitor", categoryEn = "Yemen", country = "YE", lang = "ar"),
        FeedSource("ammon_eastwest", "عمون — شرق وغرب", "الأردن", "https://www.ammonnews.net/rss.php?type=news&id=20", true, "ar", nameEn = "Ammon News — East & West", categoryEn = "Jordan", country = "JO", lang = "ar"),
        FeedSource("hala_akhbar", "هلا أخبار", "الأردن", "https://www.hala.jo/feed/", true, "ar", nameEn = "Hala Akhbar", categoryEn = "Jordan", country = "JO", lang = "ar"),
        FeedSource("ammon_economy", "عمون — اقتصاد", "اقتصاد", "https://www.ammonnews.net/rss.php?type=news&id=3", false, "ar", nameEn = "Ammon News — Economy", categoryEn = "Economy", country = "JO", lang = "ar"),
        FeedSource("saraya_politics", "سرايا — سياسة", "الأردن", "https://www.sarayanews.com/rss.php?type=news&id=2", false, "ar", nameEn = "Saraya News — Politics", categoryEn = "Jordan", country = "JO", lang = "ar"),
        FeedSource("jordannews", "Jordan News", "الأردن", "https://www.jordannews.jo/rss", false, "ar", nameEn = "Jordan News", categoryEn = "Jordan", country = "JO", lang = "en"),
        FeedSource("safa_ps", "وكالة صفا", "فلسطين", "https://safa.ps/rss", true, "ar", nameEn = "Safa Press Agency", categoryEn = "Palestine", country = "PS", lang = "ar"),
        FeedSource("alquds", "جريدة القدس", "فلسطين", "https://www.alquds.com/feed/", false, "ar", nameEn = "Al-Quds", categoryEn = "Palestine", country = "PS", lang = "ar"),
        FeedSource("raya_ps", "شبكة راية", "فلسطين", "https://www.raya.ps/rss", false, "ar", nameEn = "Raya Media Network", categoryEn = "Palestine", country = "PS", lang = "ar"),
        FeedSource("pnn_ps", "شبكة فلسطين الإخبارية", "فلسطين", "https://pnn.ps/feed", false, "ar", nameEn = "Palestine News Network", categoryEn = "Palestine", country = "PS", lang = "ar"),
        FeedSource("aljadeed", "قناة الجديد", "لبنان", "https://www.aljadeed.tv/Rss/latest-news/ar", true, "ar", nameEn = "Al Jadeed TV", categoryEn = "Lebanon", country = "LB", lang = "ar"),
        FeedSource("syriatv", "تلفزيون سوريا", "سوريا", "https://www.syria.tv/feed", true, "ar", nameEn = "Syria TV", categoryEn = "Syria", country = "SY", lang = "ar"),
        FeedSource("enabbaladi", "عنب بلدي", "سوريا", "https://www.enabbaladi.net/feed/", false, "ar", nameEn = "Enab Baladi", categoryEn = "Syria", country = "SY", lang = "ar"),
        FeedSource("alwatan_sy", "صحيفة الوطن — سوريا", "سوريا", "https://alwatan.sy/feed/", false, "ar", nameEn = "Al-Watan — Syria", categoryEn = "Syria", country = "SY", lang = "ar"),
        FeedSource("northpress", "وكالة نورث برس", "سوريا", "https://npasyria.com/feed/", false, "ar", nameEn = "North Press Agency", categoryEn = "Syria", country = "SY", lang = "ar"),
        FeedSource("halabtoday", "قناة حلب اليوم", "سوريا", "https://halabtodaytv.net/feed", false, "ar", nameEn = "Halab Today TV", categoryEn = "Syria", country = "SY", lang = "ar"),
        FeedSource("alsumaria", "السومرية", "العراق", "https://www.alsumaria.tv/Rss/iraq-latest-news/ar", true, "ar", nameEn = "Alsumaria", categoryEn = "Iraq", country = "IQ", lang = "ar"),
        FeedSource("shafaq", "شفق نيوز", "العراق", "https://shafaq.com/ar?rss=1", false, "ar", nameEn = "Shafaq News", categoryEn = "Iraq", country = "IQ", lang = "ar"),
        FeedSource("almada", "جريدة المدى", "العراق", "https://almadapaper.net/feed/", false, "ar", nameEn = "Al-Mada", categoryEn = "Iraq", country = "IQ", lang = "ar"),
        FeedSource("baghdadtoday", "وكالة بغداد اليوم", "العراق", "https://baghdadtoday.news/rss", false, "ar", nameEn = "Baghdad Today", categoryEn = "Iraq", country = "IQ", lang = "ar"),
        FeedSource("alrasheed", "الرشيد", "العراق", "https://alrasheedmedia.com/feed/", false, "ar", nameEn = "Al Rasheed", categoryEn = "Iraq", country = "IQ", lang = "ar"),
        FeedSource("sonna_so", "SONNA — الصومال", "الصومال", "https://sonna.so/so/rss.xml", true, "ar", nameEn = "SONNA — Somalia", categoryEn = "Somalia", country = "SO", lang = "so"),
        FeedSource("caasimada", "Caasimada Online", "الصومال", "https://www.caasimada.net/feed/", false, "ar", nameEn = "Caasimada Online", categoryEn = "Somalia", country = "SO", lang = "so"),
        FeedSource("sonna_en", "SONNA (English)", "الصومال", "https://sonna.so/en/rss.xml", false, "ar", nameEn = "SONNA (English)", categoryEn = "Somalia", country = "SO", lang = "en"),
        FeedSource("garowe", "Garowe Online", "الصومال", "https://www.garoweonline.com/rss", false, "ar", nameEn = "Garowe Online", categoryEn = "Somalia", country = "SO", lang = "en"),
        FeedSource("shabelle", "Shabelle Media", "الصومال", "https://shabellemedia.com/feed/", false, "ar", nameEn = "Shabelle Media", categoryEn = "Somalia", country = "SO", lang = "en"),
        FeedSource("radiodalsan", "Radio Dalsan", "الصومال", "https://radiodalsan.com/feed/", false, "ar", nameEn = "Radio Dalsan", categoryEn = "Somalia", country = "SO", lang = "en"),
        FeedSource("adi_dj", "وكالة الأنباء الجيبوتية", "جيبوتي", "https://www.adi.dj/rss", true, "ar", nameEn = "Djiboutian Information Agency", categoryEn = "Djibouti", country = "DJ", lang = "fr"),
        FeedSource("lanation_dj", "La Nation — جيبوتي", "جيبوتي", "https://www.lanation.dj/feed/", false, "ar", nameEn = "La Nation — Djibouti", categoryEn = "Djibouti", country = "DJ", lang = "fr"),
        FeedSource("foxnews", "Fox News", "أمريكا", "https://moxie.foxnews.com/google-publisher/latest.xml", true, "en", nameEn = "Fox News", categoryEn = "USA", country = "US", lang = "en"),
        FeedSource("abcnews_us", "ABC News US", "أمريكا", "https://abcnews.go.com/abcnews/topstories", false, "en", nameEn = "ABC News US", categoryEn = "USA", country = "US", lang = "en"),
        FeedSource("cbsnews", "CBS News", "أمريكا", "https://www.cbsnews.com/latest/rss/main", false, "en", nameEn = "CBS News", categoryEn = "USA", country = "US", lang = "en"),
        FeedSource("nbcnews", "NBC News", "أمريكا", "https://feeds.nbcnews.com/nbcnews/public/news", false, "en", nameEn = "NBC News", categoryEn = "USA", country = "US", lang = "en"),
        FeedSource("politico", "Politico", "أمريكا", "https://rss.politico.com/politics-news.xml", false, "en", nameEn = "Politico", categoryEn = "USA", country = "US", lang = "en"),
        FeedSource("axios", "Axios", "أمريكا", "https://api.axios.com/feed/", false, "en", nameEn = "Axios", categoryEn = "USA", country = "US", lang = "en"),
        FeedSource("bloomberg_markets", "Bloomberg Markets", "اقتصاد", "https://feeds.bloomberg.com/markets/news.rss", false, "en", nameEn = "Bloomberg Markets", categoryEn = "Economy", country = "US", lang = "en"),
        FeedSource("thehill", "The Hill", "أمريكا", "https://thehill.com/feed/", false, "en", nameEn = "The Hill", categoryEn = "USA", country = "US", lang = "en"),
        FeedSource("independent_uk", "The Independent", "بريطانيا", "https://www.independent.co.uk/rss", true, "en", nameEn = "The Independent", categoryEn = "UK", country = "GB", lang = "en"),
        FeedSource("dailymail", "Daily Mail", "بريطانيا", "https://www.dailymail.co.uk/news/index.rss", false, "en", nameEn = "Daily Mail", categoryEn = "UK", country = "GB", lang = "en"),
        FeedSource("ft_world", "Financial Times — World", "اقتصاد", "https://www.ft.com/world?format=rss", false, "en", nameEn = "Financial Times — World", categoryEn = "Economy", country = "GB", lang = "en"),
        FeedSource("eveningstandard", "Evening Standard", "بريطانيا", "https://www.standard.co.uk/news/rss", false, "en", nameEn = "Evening Standard", categoryEn = "UK", country = "GB", lang = "en"),
        FeedSource("globalnews_ca", "Global News", "كندا", "https://globalnews.ca/feed/", true, "en", nameEn = "Global News", categoryEn = "Canada", country = "CA", lang = "en"),
        FeedSource("globeandmail", "The Globe and Mail", "كندا", "https://www.theglobeandmail.com/arc/outboundfeeds/rss/category/canada/", false, "en", nameEn = "The Globe and Mail", categoryEn = "Canada", country = "CA", lang = "en"),
        FeedSource("nationalpost", "National Post", "كندا", "https://nationalpost.com/feed/", false, "en", nameEn = "National Post", categoryEn = "Canada", country = "CA", lang = "en"),
        FeedSource("citynews_toronto", "CityNews Toronto", "كندا", "https://toronto.citynews.ca/feed/", false, "en", nameEn = "CityNews Toronto", categoryEn = "Canada", country = "CA", lang = "en"),
        FeedSource("sbs_au", "SBS News", "أستراليا", "https://www.sbs.com.au/news/topic/latest/feed", true, "en", nameEn = "SBS News", categoryEn = "Australia", country = "AU", lang = "en"),
        FeedSource("smh_au", "Sydney Morning Herald", "أستراليا", "https://www.smh.com.au/rss/feed.xml", false, "en", nameEn = "Sydney Morning Herald", categoryEn = "Australia", country = "AU", lang = "en"),
        FeedSource("theage_au", "The Age", "أستراليا", "https://www.theage.com.au/rss/feed.xml", false, "en", nameEn = "The Age", categoryEn = "Australia", country = "AU", lang = "en"),
        FeedSource("guardian_au", "The Guardian — Australia", "أستراليا", "https://www.theguardian.com/australia-news/rss", false, "en", nameEn = "The Guardian — Australia", categoryEn = "Australia", country = "AU", lang = "en"),
        FeedSource("sevennews_au", "7NEWS", "أستراليا", "https://7news.com.au/news/rss", false, "en", nameEn = "7NEWS", categoryEn = "Australia", country = "AU", lang = "en"),
        FeedSource("ndtv_in", "NDTV", "الهند", "https://feeds.feedburner.com/ndtvnews-top-stories", true, "en", nameEn = "NDTV", categoryEn = "India", country = "IN", lang = "en"),
        FeedSource("indianexpress", "The Indian Express", "الهند", "https://indianexpress.com/feed/", false, "en", nameEn = "The Indian Express", categoryEn = "India", country = "IN", lang = "en"),
        FeedSource("hindustantimes", "Hindustan Times", "الهند", "https://www.hindustantimes.com/feeds/rss/india-news/rssfeed.xml", false, "en", nameEn = "Hindustan Times", categoryEn = "India", country = "IN", lang = "en"),
        FeedSource("indiatoday", "India Today", "الهند", "https://www.indiatoday.in/rss/home", false, "en", nameEn = "India Today", categoryEn = "India", country = "IN", lang = "en"),
        FeedSource("mint_in", "Mint", "اقتصاد", "https://www.livemint.com/rss/news", false, "en", nameEn = "Mint", categoryEn = "Economy", country = "IN", lang = "en"),
        FeedSource("bbc_hindi", "BBC Hindi", "الهند", "https://feeds.bbci.co.uk/hindi/rss.xml", true, "en", nameEn = "BBC Hindi", categoryEn = "India", country = "IN", lang = "hi"),
        FeedSource("aajtak", "Aaj Tak", "الهند", "https://www.aajtak.in/rss", false, "en", nameEn = "Aaj Tak", categoryEn = "India", country = "IN", lang = "hi"),
        FeedSource("bhaskar", "Dainik Bhaskar", "الهند", "https://www.bhaskar.com/rss-v1--category-1061.xml", false, "en", nameEn = "Dainik Bhaskar", categoryEn = "India", country = "IN", lang = "hi"),
        FeedSource("amarujala", "Amar Ujala", "الهند", "https://www.amarujala.com/rss/breaking-news.xml", false, "en", nameEn = "Amar Ujala", categoryEn = "India", country = "IN", lang = "hi"),
        FeedSource("elpais", "El País", "إسبانيا", "https://feeds.elpais.com/mrss-s/pages/ep/site/elpais.com/portada", true, "en", nameEn = "El País", categoryEn = "Spain", country = "ES", lang = "es"),
        FeedSource("elmundo", "El Mundo", "إسبانيا", "https://e00-elmundo.uecdn.es/elmundo/rss/portada.xml", false, "en", nameEn = "El Mundo", categoryEn = "Spain", country = "ES", lang = "es"),
        FeedSource("abc_spain", "ABC — España", "إسبانيا", "https://www.abc.es/rss/feeds/abc_EspanaEspana.xml", false, "en", nameEn = "ABC — España", categoryEn = "Spain", country = "ES", lang = "es"),
        FeedSource("lavanguardia", "La Vanguardia", "إسبانيا", "https://www.lavanguardia.com/rss/home.xml", false, "en", nameEn = "La Vanguardia", categoryEn = "Spain", country = "ES", lang = "es"),
        FeedSource("20minutos", "20 Minutos", "إسبانيا", "https://www.20minutos.es/rss/", false, "en", nameEn = "20 Minutos", categoryEn = "Spain", country = "ES", lang = "es"),
        FeedSource("tagesschau", "Tagesschau", "ألمانيا", "https://www.tagesschau.de/xml/rss2", true, "en", nameEn = "Tagesschau", categoryEn = "Germany", country = "DE", lang = "de"),
        FeedSource("spiegel", "Der Spiegel", "ألمانيا", "https://www.spiegel.de/schlagzeilen/index.rss", false, "en", nameEn = "Der Spiegel", categoryEn = "Germany", country = "DE", lang = "de"),
        FeedSource("zeit_de", "Die Zeit", "ألمانيا", "https://newsfeed.zeit.de/index", false, "en", nameEn = "Die Zeit", categoryEn = "Germany", country = "DE", lang = "de"),
        FeedSource("dw_de", "DW Deutsch", "ألمانيا", "https://rss.dw.com/xml/rss-de-all", false, "en", nameEn = "DW Deutsch", categoryEn = "Germany", country = "DE", lang = "de"),
        FeedSource("welt_de", "Die Welt", "ألمانيا", "https://www.welt.de/feeds/latest.rss", false, "en", nameEn = "Die Welt", categoryEn = "Germany", country = "DE", lang = "de"),
        FeedSource("sueddeutsche", "Süddeutsche Zeitung", "ألمانيا", "https://rss.sueddeutsche.de/rss/Topthemen", false, "en", nameEn = "Süddeutsche Zeitung", categoryEn = "Germany", country = "DE", lang = "de"),
        FeedSource("handelsblatt", "Handelsblatt", "اقتصاد", "https://www.handelsblatt.com/contentexport/feed/top-themen", false, "en", nameEn = "Handelsblatt", categoryEn = "Economy", country = "DE", lang = "de"),
        FeedSource("ntv_de", "n-tv", "ألمانيا", "https://www.n-tv.de/rss", false, "en", nameEn = "n-tv", categoryEn = "Germany", country = "DE", lang = "de"),
        FeedSource("anadolu_tr", "Anadolu — Türkçe", "تركيا", "https://www.aa.com.tr/tr/rss/default?cat=guncel", true, "en", nameEn = "Anadolu — Turkish", categoryEn = "Turkey", country = "TR", lang = "tr"),
        FeedSource("trthaber", "TRT Haber", "تركيا", "https://www.trthaber.com/sondakika.rss", false, "en", nameEn = "TRT Haber", categoryEn = "Turkey", country = "TR", lang = "tr"),
        FeedSource("hurriyet", "Hürriyet", "تركيا", "https://www.hurriyet.com.tr/rss/anasayfa", false, "en", nameEn = "Hürriyet", categoryEn = "Turkey", country = "TR", lang = "tr"),
        FeedSource("sabah_tr", "Sabah", "تركيا", "https://www.sabah.com.tr/rss/anasayfa.xml", false, "en", nameEn = "Sabah", categoryEn = "Turkey", country = "TR", lang = "tr"),
        FeedSource("cumhuriyet", "Cumhuriyet", "تركيا", "https://www.cumhuriyet.com.tr/rss", false, "en", nameEn = "Cumhuriyet", categoryEn = "Turkey", country = "TR", lang = "tr"),
        FeedSource("sozcu", "Sözcü", "تركيا", "https://www.sozcu.com.tr/feeds-rss-category-gundem", false, "en", nameEn = "Sözcü", categoryEn = "Turkey", country = "TR", lang = "tr"),
        FeedSource("dailysabah", "Daily Sabah", "تركيا", "https://www.dailysabah.com/rssFeed/home", false, "en", nameEn = "Daily Sabah", categoryEn = "Turkey", country = "TR", lang = "en"),
        FeedSource("bbc_urdu", "BBC Urdu", "باكستان", "https://feeds.bbci.co.uk/urdu/rss.xml", true, "en", nameEn = "BBC Urdu", categoryEn = "Pakistan", country = "PK", lang = "ur"),
        FeedSource("express_urdu", "Express Urdu", "باكستان", "https://www.express.pk/feed/", false, "en", nameEn = "Express Urdu", categoryEn = "Pakistan", country = "PK", lang = "ur"),
        FeedSource("expresstribune", "The Express Tribune", "باكستان", "https://tribune.com.pk/feed/home", false, "en", nameEn = "The Express Tribune", categoryEn = "Pakistan", country = "PK", lang = "en"),
        FeedSource("geonews", "Geo News", "باكستان", "https://www.geo.tv/rss/1/1", false, "en", nameEn = "Geo News", categoryEn = "Pakistan", country = "PK", lang = "en"),
        FeedSource("brecorder", "Business Recorder", "اقتصاد", "https://www.brecorder.com/feeds/latest-news", false, "en", nameEn = "Business Recorder", categoryEn = "Economy", country = "PK", lang = "en"),
        FeedSource("detik_id", "Detik", "إندونيسيا", "https://news.detik.com/rss", true, "en", nameEn = "Detik", categoryEn = "Indonesia", country = "ID", lang = "id"),
        FeedSource("antara_id", "Antara", "إندونيسيا", "https://www.antaranews.com/rss/terkini.xml", false, "en", nameEn = "Antara", categoryEn = "Indonesia", country = "ID", lang = "id"),
        FeedSource("cnnindonesia", "CNN Indonesia", "إندونيسيا", "https://www.cnnindonesia.com/nasional/rss", false, "en", nameEn = "CNN Indonesia", categoryEn = "Indonesia", country = "ID", lang = "id"),
        FeedSource("liputan6", "Liputan6", "إندونيسيا", "https://feed.liputan6.com/rss/news", false, "en", nameEn = "Liputan6", categoryEn = "Indonesia", country = "ID", lang = "id"),
        FeedSource("tribunnews", "Tribunnews", "إندونيسيا", "https://www.tribunnews.com/rss", false, "en", nameEn = "Tribunnews", categoryEn = "Indonesia", country = "ID", lang = "id"),
        FeedSource("bbc_brasil", "BBC Brasil", "البرازيل", "https://feeds.bbci.co.uk/portuguese/rss.xml", true, "en", nameEn = "BBC Brasil", categoryEn = "Brazil", country = "BR", lang = "pt"),
        FeedSource("cnnbrasil", "CNN Brasil", "البرازيل", "https://www.cnnbrasil.com.br/feed/", false, "en", nameEn = "CNN Brasil", categoryEn = "Brazil", country = "BR", lang = "pt"),
        FeedSource("metropoles_br", "Metrópoles", "البرازيل", "https://www.metropoles.com/feed", false, "en", nameEn = "Metrópoles", categoryEn = "Brazil", country = "BR", lang = "pt"),
    )
    /** Ids added in v2.0.2 with defaultOn=true (region top sources for NEW installs). */
    val newDefaultIds = presets.filter { it.defaultOn && it.id !in setOf("masrawy_egypt", "masrawy_economy") }
        .map { it.id }.toSet()
    /** Curated Egypt-only sources: shown/enabled only for the Egypt region. */
    val egyptOnlyIds = presets.filter { it.group == "eg" }.map { it.id }.toSet()
    val voices = listOf("Zephyr","Puck","Charon","Kore","Fenrir","Leda","Orus","Aoede","Callirrhoe","Autonoe",
        "Enceladus","Iapetus","Umbriel","Algieba","Despina","Erinome","Algenib","Rasalgethi","Laomedeia",
        "Achernar","Alnilam","Schedar","Gacrux","Pulcherrima","Achird","Zubenelgenubi","Vindemiatrix",
        "Sadachbia","Sadaltager","Sulafat")
}

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "settings_ds",
    produceMigrations = { ctx -> listOf(SharedPreferencesMigration(ctx, "settings")) }
)

/**
 * API key storage: AES-256-GCM with a non-exportable Android Keystore key
 * (the current recommended approach; androidx.security:security-crypto /
 * EncryptedSharedPreferences was deprecated in Apr 2025, final release 1.1.0).
 * Ciphertext+IV live in a private prefs file; the key never leaves the Keystore,
 * is never logged, and is only sent to Google. A one-shot migration reads any
 * legacy EncryptedSharedPreferences value so existing users keep their key.
 */
object SecureKey {
    private const val ALIAS = "sawtmasr_gemini_key"
    @Volatile private var available: Boolean? = null

    private fun key(): javax.crypto.SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build())
        return gen.generateKey()
    }

    fun isAvailable(): Boolean = available ?: try { key(); true } catch (e: Exception) { false }
        .also { available = it }

    fun get(context: Context): String = getNamed(context, "gemini")

    /**
     * Per-provider keys, same AES-256-GCM Keystore encryption. The original
     * Gemini key keeps its legacy "iv"/"ct" slots so existing installs are
     * untouched; other providers use iv_<name>/ct_<name>.
     */
    fun getNamed(context: Context, name: String): String {
        val prefs = context.getSharedPreferences("secure_v2", Context.MODE_PRIVATE)
        val suffix = if (name == "gemini") "" else "_$name"
        val iv = prefs.getString("iv$suffix", null); val ct = prefs.getString("ct$suffix", null)
        if (iv != null && ct != null) {
            return try {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key(),
                    GCMParameterSpec(128, Base64.decode(iv, Base64.DEFAULT)))
                String(cipher.doFinal(Base64.decode(ct, Base64.DEFAULT)), Charsets.UTF_8)
            } catch (e: Exception) { "" }
        }
        if (name != "gemini") return ""
        // One-shot legacy migration (deprecated EncryptedSharedPreferences).
        val legacyFile = File(context.applicationInfo.dataDir, "shared_prefs/secure.xml")
        if (legacyFile.exists()) {
            try {
                @Suppress("DEPRECATION")
                val master = androidx.security.crypto.MasterKey.Builder(context)
                    .setKeyScheme(androidx.security.crypto.MasterKey.KeyScheme.AES256_GCM).build()
                @Suppress("DEPRECATION")
                val legacy = androidx.security.crypto.EncryptedSharedPreferences.create(
                    context, "secure", master,
                    androidx.security.crypto.EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    androidx.security.crypto.EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
                val old = legacy.getString("gemini_key", "") ?: ""
                if (old.isNotBlank()) {
                    put(context, old)
                    legacy.edit().clear().apply()
                    return old
                }
            } catch (e: Exception) { /* legacy unreadable; user re-enters key */ }
        }
        return ""
    }

    fun put(context: Context, value: String) = putNamed(context, "gemini", value)

    fun putNamed(context: Context, name: String, value: String) {
        val prefs = context.getSharedPreferences("secure_v2", Context.MODE_PRIVATE)
        val suffix = if (name == "gemini") "" else "_$name"
        if (value.isBlank()) {
            // Remove ONLY this provider's key — never clear the whole file.
            prefs.edit().remove("iv$suffix").remove("ct$suffix").apply(); return
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val ct = cipher.doFinal(value.trim().toByteArray(Charsets.UTF_8))
        prefs.edit()
            .putString("iv$suffix", Base64.encodeToString(cipher.iv, Base64.DEFAULT))
            .putString("ct$suffix", Base64.encodeToString(ct, Base64.DEFAULT))
            .apply()
    }
}

/**
 * Settings backed by Jetpack DataStore (Preferences), migrated automatically
 * from the old SharedPreferences file. A process-wide in-memory cache keeps the
 * simple synchronous property API; writes go through DataStore transactions.
 */
class Settings(private val context: Context) {
    companion object {
        @Volatile private var cache: MutableMap<String, Any?>? = null
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
    private val map: MutableMap<String, Any?> get() {
        cache?.let { return it }
        val loaded: MutableMap<String, Any?> = runBlocking {
            context.settingsDataStore.data.first().asMap()
                .entries.associate { it.key.name to it.value as Any? }.toMutableMap()
        }
        cache = loaded
        return loaded
    }

    var apiKey: String
        get() = try { SecureKey.get(context) } catch (e: Exception) { "" }
        set(v) { try { SecureKey.put(context, v) } catch (e: Exception) { /* surfaced via secureAvailable */ } }
    val secureAvailable get() = SecureKey.isAvailable()
    fun providerKey(name: String): String =
        try { SecureKey.getNamed(context, name) } catch (e: Exception) { "" }
    fun setProviderKey(name: String, v: String) {
        try { SecureKey.putNamed(context, name, v) } catch (e: Exception) { }
    }
    private fun has(k: String) = map.containsKey(k)

    private fun s(k: String, d: String) = map[k] as? String ?: d
    private fun put(k: String, v: String) { map[k] = v
        scope.launch { context.settingsDataStore.edit { it[stringPreferencesKey(k)] = v } } }
    private fun b(k: String, d: Boolean) = map[k] as? Boolean ?: d
    private fun putB(k: String, v: Boolean) { map[k] = v
        scope.launch { context.settingsDataStore.edit { it[booleanPreferencesKey(k)] = v } } }
    private fun i(k: String, d: Int) = (map[k] as? Number)?.toInt() ?: d
    private fun f(k: String, d: Float) = (map[k] as? Number)?.toFloat() ?: d
    private fun putF(k: String, v: Float) { map[k] = v
        scope.launch { context.settingsDataStore.edit { it[floatPreferencesKey(k)] = v } } }
    private fun putI(k: String, v: Int) { map[k] = v
        scope.launch { context.settingsDataStore.edit { it[intPreferencesKey(k)] = v } } }

    /** "system" (default) | "light" | "dark" */
    var themeMode: String get() = s("themeMode", "system"); set(v) = put("themeMode", v)
    /** "egyptian" | "msa" (فصحى/عام, general default) | "english" */
    var dialect: String
        get() = MigrationDefaults.dialect(onboarded, if (has("dialect")) s("dialect", "") else null)
        set(v) = put("dialect", v)
    var tone: String get() = s("tone", "calm presenter"); set(v) = put("tone", v)
    var storyCount: Int get() = i("storyCount", 10); set(v) = putI("storyCount", v)
    var summarizerModel: String get() = s("sumModel", "gemini-3.1-flash-lite"); set(v) = put("sumModel", v)
    var ttsModel: String get() = s("ttsModel", "gemini-3.8-flash-lite-tts"); set(v) = put("ttsModel", v)
    var voice: String get() = s("voice", "Charon"); set(v) = put("voice", v)
    var style: String
        get() = MigrationDefaults.style(onboarded, if (has("style")) s("style", "") else null)
        set(v) = put("style", v)
    var speed: Float
        get() = (map["speed"] as? Number)?.toFloat() ?: 1.0f
        set(v) { map["speed"] = v
            scope.launch { context.settingsDataStore.edit { it[floatPreferencesKey("speed")] = v } } }
    var notifyHour: Int get() = i("notifyHour", 8); set(v) = putI("notifyHour", v)
    var notifyMinute: Int get() = i("notifyMinute", 0); set(v) = putI("notifyMinute", v)
    var dailyEnabled: Boolean get() = b("daily", true); set(v) = putB("daily", v)
    var customRss: String get() = s("customRss", ""); set(v) = put("customRss", v)
    var onboarded: Boolean get() = b("onboarded", false); set(v) = putB("onboarded", v)

    // ---- Self-update (kept from v1.1.0: the app reads its own GitHub release) ----
    /** Daily background check for a newer release; on by default. */
    var autoUpdate: Boolean get() = b("autoUpdate", true); set(v) = putB("autoUpdate", v)
    /** When the last update check ran, so a foreground check is not repeated for 12h. */
    var lastUpdateCheck: Long
        get() = (map["lastUpdateCheck"] as? Number)?.toLong() ?: 0L
        set(v) { map["lastUpdateCheck"] = v
            scope.launch { context.settingsDataStore.edit { it[longPreferencesKey("lastUpdateCheck")] = v } } }
    /** versionCode the user was last notified about, so one release notifies once. */
    var lastNotifiedUpdate: Int get() = i("lastNotifiedUpdate", 0); set(v) = putI("lastNotifiedUpdate", v)
    var extractArticles: Boolean get() = b("extract", true); set(v) = putB("extract", v)
    var followKeywords: String get() = s("followKw", ""); set(v) = put("followKw", v)
    var blockKeywords: String get() = s("blockKw", ""); set(v) = put("blockKw", v)
    var governorate: String get() = s("governorate", ""); set(v) = put("governorate", v)
    var retentionDays: Int get() = i("retentionDays", 14); set(v) = putI("retentionDays", v)
    var activeProfile: String get() = s("activeProfile", "morning"); set(v) = put("activeProfile", v)
    var customProfilesJson: String get() = s("customProfiles", "[]"); set(v) = put("customProfiles", v)
    // Rough usage accounting (estimates, shown in Settings).
    var usageBriefings: Int get() = i("usageBriefings", 0); set(v) = putI("usageBriefings", v)
    var usageInputTokens: Int get() = i("usageInTok", 0); set(v) = putI("usageInTok", v)
    var usageOutputTokens: Int get() = i("usageOutTok", 0); set(v) = putI("usageOutTok", v)
    var usageAudioSeconds: Int get() = i("usageAudioSec", 0); set(v) = putI("usageAudioSec", v)
    var lastUsageNote: String get() = s("lastUsage", ""); set(v) = put("lastUsage", v)
    fun sourceHealth(id: String): String = s("health_$id", "")
    fun setSourceHealth(id: String, v: String) = put("health_$id", v)
    fun sourceOn(src: FeedSource): Boolean {
        if (has("src_${src.id}")) return b("src_${src.id}", src.defaultOn)
        if (!src.defaultOn) return false
        val country = src.feedCountry
        return country.isBlank() ||
            country.equals(Regions.byId(regionId).gl, ignoreCase = true)
    }
    fun setSourceOn(src: FeedSource, on: Boolean) = putB("src_${src.id}", on)

    /**
     * v2.0.2 catalog expansion: existing installs (already onboarded) keep
     * their enabled set exactly — new region-default sources are pinned off
     * explicitly. New installs keep the defaults (region top sources on).
     */
    fun migrateCatalog202() {
        if (has("catalog202")) return
        if (onboarded) Sources.newDefaultIds.forEach { id ->
            if (!has("src_$id")) putB("src_$id", false)
        }
        putB("catalog202", true)
    }

    // ---- v2.0.0: region / categories / providers ----
    var regionId: String
        get() = MigrationDefaults.regionId(onboarded, if (has("regionId")) s("regionId", "") else null)
        set(v) = put("regionId", v)
    var googleNewsEnabled: Boolean
        get() = MigrationDefaults.googleNewsEnabled(onboarded,
            if (has("gnewsOn")) b("gnewsOn", false) else null)
        set(v) = putB("gnewsOn", v)
    var categoryIds: List<String>
        get() = s("categories", "top").split(',').map { it.trim() }
            .filter { id -> Categories.all.any { it.id == id } }
            .ifEmpty { listOf("top") }
        set(v) = put("categories", v.ifEmpty { listOf("top") }.joinToString(","))
    var customFeeds: List<CustomFeed>
        get() = CustomFeeds.parse(s("customRssList", "[]"), customRss)
        set(v) = put("customRssList", CustomFeeds.serialize(v))

    var summarizerProvider: String get() = s("sumProvider", "gemini"); set(v) = put("sumProvider", v)
    var ttsProvider: String get() = s("ttsProvider", "gemini"); set(v) = put("ttsProvider", v)

    fun sumBaseUrl(presetId: String): String =
        s("sum_${presetId}_base", SummarizerPresets.byId(presetId).defaultBaseUrl)
    fun setSumBaseUrl(presetId: String, v: String) = put("sum_${presetId}_base", v.trim())
    fun sumModel(presetId: String): String = when (presetId) {
        "gemini" -> summarizerModel
        else -> s("sum_${presetId}_model", SummarizerPresets.byId(presetId).defaultModel)
    }
    fun setSumModel(presetId: String, v: String) {
        if (presetId == "gemini") summarizerModel = v.trim()
        else put("sum_${presetId}_model", v.trim())
    }
    fun sumHeaders(presetId: String): String = s("sum_${presetId}_headers", "")
    fun setSumHeaders(presetId: String, v: String) = put("sum_${presetId}_headers", v)
    fun sumKey(presetId: String): String =
        if (presetId == "gemini") apiKey else providerKey("sum_$presetId")
    fun setSumKey(presetId: String, v: String) {
        if (presetId == "gemini") apiKey = v else setProviderKey("sum_$presetId", v)
    }
    fun summarizerConfig(): ProviderConfig {
        val preset = SummarizerPresets.byId(summarizerProvider)
        return ProviderConfig(preset.id, preset.nameAr, sumBaseUrl(preset.id),
            sumKey(preset.id), sumModel(preset.id),
            extraHeaders = sumHeaders(preset.id), keyOptional = preset.keyOptional,
            endpointPath = advString("sum", preset.id, "endpoint", ""),
            authHeader = advString("sum", preset.id, "authHeader", "Authorization"),
            authPrefix = advString("sum", preset.id, "authPrefix", "Bearer "),
            extraBody = advString("sum", preset.id, "extraBody", ""),
            temperature = advFloat("sum", preset.id, "temperature", 0.4f).toDouble(),
            topP = advFloat("sum", preset.id, "topP", -1f).toDouble(),
            maxTokens = advInt("sum", preset.id, "maxTokens", 0),
            timeoutSec = advInt("sum", preset.id, "timeout", 90),
            retryCount = advInt("sum", preset.id, "retry", 0), nameEn = preset.nameEn)
    }

    fun ttsBaseUrl(presetId: String): String =
        s("tts_${presetId}_base", TtsPresets.byId(presetId).defaultBaseUrl)
    fun setTtsBaseUrl(presetId: String, v: String) = put("tts_${presetId}_base", v.trim())
    fun ttsModelFor(presetId: String): String = when (presetId) {
        "gemini" -> ttsModel
        else -> s("tts_${presetId}_model", TtsPresets.byId(presetId).defaultModel)
    }
    fun setTtsModelFor(presetId: String, v: String) {
        if (presetId == "gemini") ttsModel = v.trim()
        else put("tts_${presetId}_model", v.trim())
    }
    fun ttsVoiceFor(presetId: String): String = when (presetId) {
        "gemini" -> voice
        else -> s("tts_${presetId}_voice", TtsPresets.byId(presetId).defaultVoice)
    }
    fun setTtsVoiceFor(presetId: String, v: String) {
        if (presetId == "gemini") voice = v.trim()
        else put("tts_${presetId}_voice", v.trim())
    }
    fun ttsInstructions(presetId: String): String = s("tts_${presetId}_instructions", "")
    fun setTtsInstructions(presetId: String, v: String) = put("tts_${presetId}_instructions", v)
    fun ttsKey(presetId: String): String = when (presetId) {
        "gemini" -> apiKey
        // Same-family fallback: one OpenAI key entered for the summarizer
        // also works for OpenAI TTS until a dedicated one is saved.
        else -> providerKey("tts_$presetId").ifBlank {
            if (presetId in listOf("openai", "custom")) providerKey("sum_$presetId") else ""
        }
    }
    fun setTtsKey(presetId: String, v: String) {
        if (presetId == "gemini") apiKey = v else setProviderKey("tts_$presetId", v)
    }
    fun ttsConfig(): ProviderConfig {
        val preset = TtsPresets.byId(ttsProvider)
        return ProviderConfig(preset.id, preset.nameAr, ttsBaseUrl(preset.id),
            ttsKey(preset.id), ttsModelFor(preset.id), voice = ttsVoiceFor(preset.id),
            instructions = ttsInstructions(preset.id), keyOptional = preset.keyOptional,
            endpointPath = advString("tts", preset.id, "endpoint", ""),
            authHeader = advString("tts", preset.id, "authHeader", "Authorization"),
            authPrefix = advString("tts", preset.id, "authPrefix", "Bearer "),
            extraBody = advString("tts", preset.id, "extraBody", ""),
            timeoutSec = advInt("tts", preset.id, "timeout", 90),
            retryCount = advInt("tts", preset.id, "retry", 0),
            ttsFormat = advString("tts", preset.id, "format", "mp3"), nameEn = preset.nameEn)
    }

    // ---- Advanced provider escape hatches (per preset) ----
    fun advString(kind: String, presetId: String, field: String, default: String): String =
        s("${kind}_${presetId}_adv_$field", default)
    fun setAdvString(kind: String, presetId: String, field: String, v: String) =
        put("${kind}_${presetId}_adv_$field", v)
    fun advInt(kind: String, presetId: String, field: String, default: Int): Int =
        i("${kind}_${presetId}_adv_$field", default)
    fun setAdvInt(kind: String, presetId: String, field: String, v: Int) =
        putI("${kind}_${presetId}_adv_$field", v)
    fun advFloat(kind: String, presetId: String, field: String, default: Float): Float =
        f("${kind}_${presetId}_adv_$field", default)
    fun setAdvFloat(kind: String, presetId: String, field: String, v: Float) =
        putF("${kind}_${presetId}_adv_$field", v)

    // ---- Provider profiles + fallback chains ----
    fun providerProfiles(kind: String): List<ProviderProfile> =
        ProviderProfiles.parse(s("${kind}Profiles", "[]"))
    fun setProviderProfiles(kind: String, list: List<ProviderProfile>) =
        put("${kind}Profiles", ProviderProfiles.serialize(list))
    fun fallbackChain(kind: String): List<String> =
        s("${kind}FallbackChain", "").split(',').map { it.trim() }.filter { it.isNotEmpty() }
    fun setFallbackChain(kind: String, ids: List<String>) =
        put("${kind}FallbackChain", ids.joinToString(","))
    var fallbackEnabled: Boolean get() = b("fallbackOn", true); set(v) = putB("fallbackOn", v)

    fun profileConfig(kind: String, profile: ProviderProfile): ProviderConfig {
        val nameAr = if (kind == "sum")
            SummarizerPresets.byId(profile.presetId).nameAr
        else TtsPresets.byId(profile.presetId).nameAr
        val nameEn = if (kind == "sum")
            SummarizerPresets.byId(profile.presetId).nameEn
        else TtsPresets.byId(profile.presetId).nameEn
        val key = providerKey("profile_${kind}_${profile.id}").ifBlank {
            if (kind == "sum") sumKey(profile.presetId) else ttsKey(profile.presetId)
        }
        return ProviderConfig(profile.presetId, "${profile.name} ($nameAr)",
            profile.baseUrl, key, profile.model, voice = profile.voice,
            extraHeaders = profile.headers, instructions = profile.instructions,
            keyOptional = profile.presetId in listOf("ollama", "lmstudio", "android"),
            endpointPath = profile.endpointPath, authHeader = profile.authHeader,
            authPrefix = profile.authPrefix, extraBody = profile.extraBody,
            temperature = profile.temperature, topP = profile.topP,
            maxTokens = profile.maxTokens, timeoutSec = profile.timeoutSec,
            retryCount = profile.retryCount, ttsFormat = profile.ttsFormat,
            nameEn = "${profile.name} ($nameEn)")
    }

    // ---- Editable prompts / greeting / sign-off ----
    var promptBriefing: String get() = s("promptBriefing", ""); set(v) = put("promptBriefing", v)
    var promptOne: String get() = s("promptOne", ""); set(v) = put("promptOne", v)
    var greetingText: String get() = s("greetingText", ""); set(v) = put("greetingText", v)
    var signOffText: String get() = s("signOffText", ""); set(v) = put("signOffText", v)

    // ---- Editorial selection (v2.0.2): big pool -> AI editor -> briefing ----
    /** Free-text "what matters to me", fed to the editor prompt. */
    var interests: String get() = s("interests", ""); set(v) = put("interests", v)
    /** "light" | "balanced" | "strict" junk filtering. */
    var editorStrictness: String get() = s("editorStrict", "balanced"); set(v) = put("editorStrict", v)
    /** Candidate pool = storyCount x this (capped in EditorialLogic). */
    var poolMultiplier: Int get() = i("poolMult", 5); set(v) = putI("poolMult", v.coerceIn(1, 10))
    var junkFilterEnabled: Boolean get() = b("junkFilter", true); set(v) = putB("junkFilter", v)
    var promptEditor: String get() = s("promptEditor", ""); set(v) = put("promptEditor", v)

    // ---- Briefing controls ----
    /** "short" | "medium" | "long" */
    var summaryLength: String get() = s("summaryLength", "medium"); set(v) = put("summaryLength", v)
    /** "newest" | "priority" | "category" */
    var ordering: String get() = s("ordering", "newest"); set(v) = put("ordering", v)
    var dedupeEnabled: Boolean get() = b("dedupeOn", true); set(v) = putB("dedupeOn", v)
    /** 0.35 (aggressive) .. 0.75 (only near-identical) */
    var dedupeSensitivity: Float get() = f("dedupeSens", 0.55f); set(v) = putF("dedupeSens", v)
    fun sourceWeight(id: String): Int = i("weight_$id", 0)
    fun setSourceWeight(id: String, v: Int) = putI("weight_$id", v.coerceIn(-2, 2))

    // ---- Audio / player ----
    var chunkMaxChars: Int get() = i("chunkMaxChars", 0); set(v) = putI("chunkMaxChars", v)
    var preloadCount: Int get() = i("preloadCount", 2); set(v) = putI("preloadCount", v.coerceIn(0, 4))
    var cacheRetentionDays: Int get() = i("cacheDays", 30); set(v) = putI("cacheDays", v)
    var cacheMaxMb: Int get() = i("cacheMaxMb", 200); set(v) = putI("cacheMaxMb", v)
    var skipSeconds: Int get() = i("skipSeconds", 15); set(v) = putI("skipSeconds", v)

    // ---- Schedule (second time + days) ----
    var daily2Enabled: Boolean get() = b("daily2", false); set(v) = putB("daily2", v)
    var notify2Hour: Int get() = i("notify2Hour", 18); set(v) = putI("notify2Hour", v)
    var notify2Minute: Int get() = i("notify2Minute", 0); set(v) = putI("notify2Minute", v)
    /** Calendar.DAY_OF_WEEK values 1=Sun..7=Sat; empty = every day. */
    var scheduleDays: List<Int>
        get() = s("scheduleDays", "").split(',').mapNotNull { it.trim().toIntOrNull() }
        set(v) = put("scheduleDays", v.joinToString(","))

    // ---- UI language / mode / accessibility ----
    /** "system" | "ar" | "en" */
    var uiLanguage: String get() = s("uiLanguage", if (onboarded) "ar" else "system")
        set(v) = put("uiLanguage", v)
    /** "simple" | "advanced" — existing installs keep everything visible. */
    var uiMode: String get() = s("uiMode", if (onboarded) "advanced" else "simple")
        set(v) = put("uiMode", v)
    var dynamicColor: Boolean get() = b("dynamicColor", true); set(v) = putB("dynamicColor", v)
    /** "teal" | "blue" | "purple" | "green" | "amber" */
    var accent: String get() = s("accent", "teal"); set(v) = put("accent", v)
    var highContrast: Boolean get() = b("highContrast", false); set(v) = putB("highContrast", v)
    var boldText: Boolean get() = b("boldText", false); set(v) = putB("boldText", v)
    /** In-app font scale multiplier on top of the system scale. */
    var fontScale: Float get() = f("fontScale", 1.0f); set(v) = putF("fontScale", v.coerceIn(0.85f, 1.6f))
    var largeTargets: Boolean get() = b("largeTargets", false); set(v) = putB("largeTargets", v)
    var reducedMotion: Boolean get() = b("reducedMotion", false); set(v) = putB("reducedMotion", v)
    var hapticsEnabled: Boolean get() = b("haptics", true); set(v) = putB("haptics", v)
    var verboseSource: Boolean get() = b("verbSource", true); set(v) = putB("verbSource", v)
    var verboseTime: Boolean get() = b("verbTime", true); set(v) = putB("verbTime", v)
    var verbosePosition: Boolean get() = b("verbPosition", true); set(v) = putB("verbPosition", v)
    /** "full" | "short" | "visual" (status text + haptic, no spoken announcement) */
    var completionStyle: String get() = s("completionStyle", "full"); set(v) = put("completionStyle", v)

    // ---- Backup / reset ----
    fun exportJson(includeKeys: Boolean): String {
        val keys = if (!includeKeys) emptyMap() else buildMap {
            put("gemini", apiKey)
            SummarizerPresets.all.forEach { if (it.id != "gemini") put("sum_${it.id}", sumKey(it.id)) }
            TtsPresets.all.forEach { if (it.id != "gemini") put("tts_${it.id}", providerKey("tts_${it.id}")) }
            listOf("sum", "tts").forEach { kind ->
                providerProfiles(kind).forEach { p ->
                    put("profile_${kind}_${p.id}", providerKey("profile_${kind}_${p.id}"))
                }
            }
        }
        return SettingsBackup.build(map.toMap(), includeKeys, keys)
    }

    /** Returns number of settings applied, or -1 if the file isn't ours. */
    fun importJson(raw: String): Int {
        val parsed = SettingsBackup.parse(raw) ?: return -1
        var applied = 0
        parsed.values.forEach { (k, v) ->
            when (v) {
                is String -> { put(k, v); applied++ }
                is Boolean -> { putB(k, v); applied++ }
                is Number -> {
                    // DataStore preferences are typed; store ints as ints,
                    // anything with a fraction as float.
                    if (v.toDouble() == v.toInt().toDouble() &&
                        k !in listOf("speed", "fontScale", "dedupeSens")) putI(k, v.toInt())
                    else putF(k, v.toFloat())
                    applied++
                }
            }
        }
        parsed.keys.forEach { (name, v) ->
            if (name == "gemini") apiKey = v else setProviderKey(name, v)
        }
        return applied
    }

    /** Full reset: settings + all provider keys. History is kept unless cleared separately. */
    fun resetAll() {
        map.clear()
        scope.launch { context.settingsDataStore.edit { it.clear() } }
        try {
            context.getSharedPreferences("secure_v2", Context.MODE_PRIVATE)
                .edit().clear().apply()
        } catch (e: Exception) { }
    }
}

/** Tolerant RSS/Atom parsing for messy Egyptian feeds. Pure Kotlin/JVM so it is unit-testable. */
object FeedParser {
    fun repair(raw: String): String {
        var t = raw.removePrefix("\uFEFF")
        // strip invalid XML control chars and replacement chars
        t = t.filter { c -> c == '\n' || c == '\r' || c == '\t' || c.code >= 0x20 }
        t = t.replace("\uFFFD", "")
        // fix common undeclared HTML entities outside CDATA (simple global pass is fine for feeds)
        val entities = mapOf("&nbsp;" to " ", "&mdash;" to "—", "&ndash;" to "–", "&hellip;" to "…",
            "&laquo;" to "«", "&raquo;" to "»", "&rsquo;" to "’", "&lsquo;" to "‘",
            "&rdquo;" to "”", "&ldquo;" to "“", "&copy;" to "©")
        for ((k, v) in entities) t = t.replace(k, v)
        // bare ampersands not starting a valid entity
        t = t.replace(Regex("&(?!(amp|lt|gt|quot|apos|#[0-9]+|#x[0-9a-fA-F]+);)"), "&amp;")
        return t
    }

    private fun tag(block: String, vararg names: String): String {
        for (n in names) {
            val m = Regex("(?is)<$n(?:\\s[^>]*)?>(.*?)</$n>").find(block)
            if (m != null) {
                // Links are URLs, not prose: cleanText would strip them.
                if (n == "link" || n == "guid") return decodeEntities(
                    m.groupValues[1].replace(
                        Regex("(?is)<!\\[CDATA\\[(.*?)\\]\\]>")) { it.groupValues[1] }
                        .replace(Regex("(?is)</?[a-zA-Z][^>]*>"), "")).trim()
                return cleanText(m.groupValues[1])
            }
            val self = Regex("(?is)<$n[^>]*href\\s*=\\s*\"([^\"]+)\"").find(block)
            if (self != null && n == "link") return self.groupValues[1].trim()
        }
        return ""
    }

    /**
     * Canonical text cleaner for EVERY story field (title, description,
     * extracted article text) and as a final guard before the summarizer
     * and any TTS provider. v2.0.2 root-cause fix: the old version stripped
     * tags BEFORE decoding entities, so Google News' entity-escaped HTML
     * (&lt;a href=...&gt;) survived stripping and was then resurrected into
     * real markup that reached the reader, summarizer and TTS. Now we
     * decode + strip repeatedly until stable (double-escaped cases too),
     * drop script/style content entirely, keep paragraph breaks, and
     * remove bare URLs left over from anchor hrefs. Legitimate text such
     * as "5 > 3" or "<3" is untouched (a tag must start with a letter).
     */
    fun cleanText(s: String): String {
        var t = s
        repeat(4) {
            val before = t
            t = t.replace(Regex("(?is)<!\\[CDATA\\[(.*?)\\]\\]>")) { it.groupValues[1] }
            t = t.replace(Regex("(?is)<(script|style)\\b[^>]*>.*?</\\1\\s*>"), " ")
            t = t.replace(Regex("(?is)<!--.*?-->"), " ")
            t = t.replace(Regex("(?is)<br\\s*/?>"), "\n")
            t = t.replace(Regex("(?is)</(p|div|li|ul|ol|h[1-6]|tr|blockquote|article|section)\\s*>"), "\n")
            t = t.replace(Regex("(?is)<li\\b[^>]*>"), "\n")
            t = t.replace(Regex("(?is)</?[a-zA-Z][a-zA-Z0-9-]*(\\s[^>]*)?/?>"), " ")
            t = decodeEntities(t)
            if (t == before) return@repeat
        }
        t = t.replace("\uFFFD", "")
        t = t.replace(Regex("(?i)\\bhttps?://\\S+"), " ")
        t = t.replace(Regex("(?i)\\bwww\\.[^\\s]+"), " ")
        t = t.lines().map { it.replace(Regex("[ \\t\\u00A0]+"), " ").trim() }
            .filter { it.isNotEmpty() }.joinToString("\n")
        t = t.replace(Regex("\n{3,}"), "\n\n").trim()
        t = t.replace(Regex("(?i)[،,.\\s]*(للتفاصيل من هنا|التفاصيل من هنا|اقرأ المزيد|للمزيد من التفاصيل)\\s*\\.?\\s*$"), "").trim()
        t = t.replace(Regex("\\.\\.\\.$"), "…")
        return t
    }

    fun decodeEntities(s: String): String {
        var t = s
        val named = mapOf(
            "&lt;" to "<", "&gt;" to ">", "&quot;" to "\"", "&apos;" to "'",
            "&#39;" to "'", "&nbsp;" to " ", "&mdash;" to "—", "&ndash;" to "–",
            "&hellip;" to "…", "&laquo;" to "«", "&raquo;" to "»",
            "&rsquo;" to "’", "&lsquo;" to "‘", "&rdquo;" to "”", "&ldquo;" to "“",
            "&copy;" to "©", "&reg;" to "®", "&trade;" to "™", "&deg;" to "°",
            "&middot;" to "·", "&bull;" to "•", "&zwnj;" to "", "&zwj;" to "",
            "&lrm;" to "", "&rlm;" to "")
        for ((k, v) in named) t = t.replace(k, v)
        t = Regex("&#(\\d+);").replace(t) { m ->
            m.groupValues[1].toIntOrNull()?.takeIf { it in 1..0x10FFFF }
                ?.let { String(Character.toChars(it)) } ?: "" }
        t = Regex("&#x([0-9a-fA-F]+);").replace(t) { m ->
            m.groupValues[1].toIntOrNull(16)?.takeIf { it in 1..0x10FFFF }
                ?.let { String(Character.toChars(it)) } ?: "" }
        return t.replace("&amp;", "&")
    }

    /**
     * Google News descriptions are usually just a related-articles link
     * list, not article text. After cleaning, if the description is only
     * the headline repeated and/or short headline-like lines, drop it —
     * headline + source is the honest content.
     */
    fun dropLinkListDescription(title: String, description: String): String {
        val desc = description.trim()
        if (desc.isEmpty()) return ""
        val normTitle = title.trim().trimEnd('.', '…')
        val lines = desc.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val first = lines.firstOrNull() ?: return ""
        val startsWithTitle = normTitle.isNotEmpty() &&
            (first.startsWith(normTitle) || normTitle.startsWith(first.trimEnd('.', '…')))
        if (startsWithTitle && lines.all { it.length <= 220 } &&
            lines.drop(1).none { it.length > 160 }) return ""
        if (desc == normTitle || desc == title.trim()) return ""
        return desc
    }

    fun canonicalUrl(url: String): String {
        var u = decodeEntities(url.trim())
        val q = u.indexOf('?')
        if (q >= 0) {
            val base = u.substring(0, q)
            val kept = u.substring(q + 1).split('&').filter { p ->
                val k = p.substringBefore('=').lowercase()
                !k.startsWith("utm_") && k !in setOf("traffic_source", "fbclid", "gclid", "ref", "output")
            }
            u = if (kept.isEmpty()) base else base + "?" + kept.joinToString("&")
        }
        return u
    }

    fun parse(raw: String, source: String, category: String): List<Story> {
        val xml = repair(raw)
        val blocks = Regex("(?is)<item(?:\\s[^>]*)?>(.*?)</item>").findAll(xml).map { it.groupValues[1] }.toList()
            .ifEmpty { Regex("(?is)<entry(?:\\s[^>]*)?>(.*?)</entry>").findAll(xml).map { it.groupValues[1] }.toList() }
        return blocks.mapNotNull { b ->
            var title = tag(b, "title")
            if (title.isBlank()) return@mapNotNull null
            var desc = tag(b, "description", "summary", "content:encoded", "content")
            val link = canonicalUrl(tag(b, "link", "guid"))
            val dateStr = tag(b, "pubDate", "published", "updated", "dc:date", "date")
            val img = Regex("(?is)<(?:media:thumbnail|media:content|enclosure)[^>]*url\\s*=\\s*\"([^\"]+)\"")
                .find(b)?.groupValues?.get(1)?.let { decodeEntities(it) } ?: ""
            // Google News items carry the real publisher in <source> and
            // repeat it as a " - Publisher" title suffix; the description
            // is a related-articles link list, not article text.
            val itemSource = tag(b, "source")
            val storySource = itemSource.ifBlank { source }
            if (itemSource.isNotBlank()) {
                for (sep in listOf(" - ", " – ", " | ")) {
                    if (title.endsWith(sep + itemSource)) {
                        title = title.removeSuffix(sep + itemSource).trim(); break
                    }
                }
                desc = dropLinkListDescription(title, desc)
            } else {
                desc = dropLinkListDescription(title, desc)
            }
            Story(title, desc.take(600), link, storySource, category, parseDate(dateStr), img)
        }
    }

    private val cairo: TimeZone = TimeZone.getTimeZone("Africa/Cairo")
    private val arabicMonths = mapOf("يناير" to 0, "فبراير" to 1, "مارس" to 2, "أبريل" to 3, "ابريل" to 3,
        "مايو" to 4, "يونيو" to 5, "يوليو" to 6, "أغسطس" to 7, "اغسطس" to 7, "سبتمبر" to 8,
        "أكتوبر" to 9, "اكتوبر" to 9, "نوفمبر" to 10, "ديسمبر" to 11)

    fun parseDate(s0: String): Long {
        val s = s0.trim(); if (s.isEmpty()) return 0
        // Arabic: الأربعاء، 23 ديسمبر 2026 10:12 م
        val ar = Regex("(\\d{1,2})\\s+(\\S+)\\s+(\\d{4})(?:\\s+(\\d{1,2}):(\\d{2})\\s*([صم])?)?").find(s)
        if (ar != null && arabicMonths.containsKey(ar.groupValues[2])) {
            var hour = ar.groupValues[4].toIntOrNull() ?: 0
            val min = ar.groupValues[5].toIntOrNull() ?: 0
            when (ar.groupValues[6]) { "م" -> if (hour < 12) hour += 12; "ص" -> if (hour == 12) hour = 0 }
            val cal = Calendar.getInstance(cairo)
            cal.set(ar.groupValues[3].toInt(), arabicMonths[ar.groupValues[2]]!!,
                ar.groupValues[1].toInt(), hour, min, 0); cal.set(Calendar.MILLISECOND, 0)
            return cal.timeInMillis
        }
        val patterns = listOf(
            "EEE, dd MMM yyyy HH:mm:ss Z" to null,          // RFC-822 with tz
            "EEE, dd MMM yyyy HH:mm:ss zzz" to null,
            "yyyy-MM-dd'T'HH:mm:ssXXX" to null,             // ISO
            "yyyy-MM-dd'T'HH:mm:ss'Z'" to TimeZone.getTimeZone("UTC"),
            "MM/dd/yyyy h:mm:ss a" to cairo,                // Masrawy US format, no tz
            "MM/dd/yyyy HH:mm:ss" to cairo,
            "yyyy-MM-dd HH:mm:ss" to cairo,
            "EEE, dd MMM yyyy HH:mm:ss" to TimeZone.getTimeZone("UTC"),
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX" to null,
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'" to TimeZone.getTimeZone("UTC"),
            "dd MMM yyyy HH:mm:ss Z" to null
        )
        for ((p, tz) in patterns) {
            try {
                val f = SimpleDateFormat(p, Locale.US); f.isLenient = false
                if (tz != null) f.timeZone = tz
                val parsed = f.parse(s)?.time ?: continue
                // Some feeds mislabel timezone, dating items hours in the
                // future; clamp so they don't pin to the top forever.
                return minOf(parsed, System.currentTimeMillis())
            } catch (e: Exception) { /* try next */ }
        }
        return 0
    }
}

object Dedupe {
    fun normalize(title: String): String {
        var t = title.lowercase()
        t = t.replace(Regex("[\u064B-\u0652\u0640]"), "") // diacritics + tatweel
        t = t.replace('ة', 'ه').replace('ى', 'ي').replace('إ', 'ا').replace('أ', 'ا').replace('آ', 'ا')
        t = t.replace(Regex("[٠-٩]")) { (it.value[0].code - 0x660).toString() }
        t = t.replace(Regex("[^\\p{L}\\p{N} ]"), " ")
        return t.replace(Regex("\\s+"), " ").trim()
    }
    private fun tokens(t: String) = normalize(t).split(' ').filter { it.length > 2 }.toSet()
    fun similar(a: String, b: String, sensitivity: Double = 0.55): Boolean {
        val ta = tokens(a); val tb = tokens(b)
        if (ta.isEmpty() || tb.isEmpty()) return false
        val inter = ta.intersect(tb).size.toDouble()
        val jaccard = inter / ta.union(tb).size
        val containment = inter / minOf(ta.size, tb.size)
        return jaccard >= sensitivity || containment >= (sensitivity + 0.25).coerceAtMost(0.95)
    }
    /** Keep first occurrence (caller sorts by source priority/freshness). Cap repeated topic words. */
    fun dedupe(stories: List<Story>, perTopicCap: Int = 2, sensitivity: Double = 0.55): List<Story> {
        val kept = mutableListOf<Story>()
        val topicCounts = mutableMapOf<String, Int>()
        for (s in stories) {
            if (kept.any { similar(it.title, s.title, sensitivity) || (it.link.isNotEmpty() && it.link == s.link) }) continue
            val topic = tokens(s.title).firstOrNull { it.length > 3 } ?: ""
            val c = topicCounts.getOrDefault(topic, 0)
            if (topic.isNotEmpty() && c >= perTopicCap && kept.size >= 4) continue
            topicCounts[topic] = c + 1
            kept.add(s)
        }
        return kept
    }
}
