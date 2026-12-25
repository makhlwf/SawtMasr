# Egyptian feed live test — 2026-12-23 ~22:16 EET

Tested live by fetching the actual feeds. Grades are for use in the daily briefing app.

## Masrawy (مصراوي) — Grade A, primary source
- Egypt/local feed (`masrawy.com/rss/feed/35`) and Economy feed (`/rss/feed/206/اقتصاد`) both returned fresh items minutes old at test time, with title, useful 1–2 sentence description, article link, thumbnail, and timestamp.
- Category feeds exist for Egypt, governorates, economy, sports, accidents, world, etc. — perfect for the category picker.
- Quirks: item dates use US format with no timezone (assume Africa/Cairo); some descriptions end with “للتفاصيل من هنا” (“details here”) which the cleaner must strip; occasional replacement characters (�) in text; items are not perfectly time-ordered. Some clients have reported 403s, so send a browser-like user-agent.

## Youm7 (اليوم السابع) — Grade A-, primary source
- Breaking-news section feed (`youm7.com/rss/SectionRss?SectionID=319`) returned ~40 fresh items with title, short description, Arabic date/time, link, and image.
- SectionID=88 returned the identical breaking feed, so section IDs must be discovered from Youm7's RSS directory page during development and verified per category — do not trust random IDs.
- Quirks: Arabic-language dates need a custom parser; descriptions are short (article extraction helps for top stories); heavy repetition of the same developing story (e.g. many weather/air-quality items in one evening) — dedupe and per-topic caps are essential. Other RSS readers have reported malformed XML from these feeds, so the tolerant repair layer stays.

## Al-Masry Al-Youm (المصري اليوم) — Grade B, secondary
- Main feed (`almasryalyoum.com/rss/rssfeeds`) works and has section feeds (Egypt, economy, sports, accidents, arts, tech...), with title, truncated description, link, and proper timezone-aware dates.
- Problem found live: newest item was ~8.5 hours old at test time while Masrawy/Youm7 were minutes old. Either the feed lags or it is cached hard. Use it for depth/opinion, not breaking freshness, and re-test at prototype stage. Occasional replacement characters in titles.

## Al Jazeera Arabic (الجزيرة نت) — Grade A for world/regional
- Official Arabic RSS returned fresh items with title, category, link, and timezone-aware dates.
- No descriptions in the feed, so summaries need article extraction or headline-only treatment. Tracking parameters on links must be stripped for canonical URLs. Best as the optional world/regional layer, not Egypt-local.

## Verified to have feeds, URLs still to discover in prototype
- Al-Ahram, Al-Shorouk, Cairo24, El Watan (Egypt), Al-Masry Al-Youm sections: independent feed registries verified their RSS feeds in October 2026, but exact feed URLs were not confirmed live in this test. The prototype should use feed autodiscovery from each homepage/RSS directory and verify each preset before shipping it.
- Sada El Balad: no clear public RSS found in this test; leave out of presets unless autodiscovery finds one.

## Cross-source observations
- The same story clusters everywhere (tonight: Mohamed Mounir tributes, dust/air-quality weather, cabinet decisions). Arabic-aware dedupe + one-version-per-story is the difference between a briefing and a repetition loop.
- Feed descriptions from Masrawy/Youm7 are usually enough for a 2–3 sentence spoken summary; full article extraction is only needed for the top stories or when the user asks for a longer briefing. That keeps LLM input small and cheap.
- Date parsing must handle: RFC-822 with timezone, US format without timezone, and full Arabic dates with ص/م. All normalized to Africa/Cairo.
- Text cleaning must strip boilerplate (“للتفاصيل من هنا”), replacement characters, HTML entities, and tracking parameters.

## Recommended preset stack for v1
1. Masrawy — Egypt, governorates, economy, sports (primary local)
2. Youm7 — breaking + verified sections (primary local)
3. Al-Masry Al-Youm — sections (secondary, depth)
4. Al Jazeera Arabic — optional world layer
5. Google News Egypt Arabic edition — fallback/discovery, keyword and place feeds
Then add Al-Ahram, Al-Shorouk, Cairo24, El Watan presets after live URL verification.

---

# v2.0.0 catalog re-test — 2026-12-25 (02:20 UTC)

Method: real HTTPS GET with the app's user-agent, parse item/entry count,
newest pubDate age. Ship rule: HTTP 200 + ≥3 parseable items + fresh.
Google News editions/topics also spot-checked (EG/LY/SA/MA/MR/PS/YE/SD ar,
US/GB/IN en, WORLD/NATION/TECHNOLOGY/ENTERTAINMENT/SCIENCE/HEALTH topics —
all 200 with items; some small Arabic editions return a generic Arabic
front page rather than a truly local one; HEALTH topic is sparse).

## Shipped in the v2.0.0 catalog (39 feeds)
Egypt: Masrawy Egypt/Economy/World (10 items each), Al-Masry Al-Youm
(20 items, newest ~14.7h), Google News Egypt + Sports + Business.
Arabic: BBC Arabic (24, ~1.2h), DW Arabic (46, fresh), Sky News Arabia
(69, ~0.7h), Al Jazeera Arabic (25, ~3.8h), RT Arabic (100, ~1.8h),
Anadolu Arabic (30, ~5h), Asharq Al-Awsat (300, ~0.2h), Annahar Lebanon
(49, ~0.1h), SANA Syria (150, fresh), Hespress Morocco (12, ~0.4h),
Mosaique Tunisia (40, ~1h), Ennahar Algeria (10, ~3.4h).
English: BBC World/Top/Business/Technology/Sport, Guardian World, NPR,
Al Jazeera English, DW English, Sky News UK, ABC Australia, CBC Canada,
Times of India, The Hindu, Dawn Pakistan, Japan Times, NYT World,
Washington Post World, The Verge, Ars Technica (all 200, fresh).

## Tested and NOT shipped (dead/blocked on 2026-12-25)
Youm7 (RSS now redirects to an HTML section page — removed from presets;
it was live in Dec 2026 v1.x), Al Arabiya 403, France 24 Arabic+English
403, Euronews Arabic 403, Monte Carlo Doualiya 403, TRT Arabi 404,
Al Mayadeen connection closed, Asharq News 404, Alhurra 404, Shorouk
HTML-only, Cairo24 404, El Watan 403, Al-Ahram 403, Sabq 403, Okaz
200-but-no-items, Al Bayan 404, Emarat Al Youm 404, Al Rai no-items,
Al Qabas 404, Oman News Agency closed, BNA 405, QNA 404, Ammon no-items,
Roya closed, Al Ghad 403, Al Akhbar Lebanon closed, Ma'an 403, Wafa 404,
Al Sumaria/Rudaw/Shafaq no-items, Le360 404, TAP closed, El Khabar 404,
Al Wasat Libya 403, Lana no-items, Saba Yemen 404, Sudan Tribune 403,
ESPN 202/no-items. Any of these can be re-added by the user as a custom
source if they return — that is the point of the custom-source system.

## v2.0.2 catalog expansion (live-verified 2026-12-25, ~04:00–04:35 UTC)

Method: every candidate fetched live with a browser-like User-Agent,
parsed with RSS/Atom item extraction equivalent to the app parser,
checked HTTP 200 + title/link/date + item count + newest-item age +
description quality. Only passing feeds ship. Catalog: **163 feeds**
(was 39). Per-country shipped counts (including pre-existing):
EG 13, LY 4, SD 3, MA 4, DZ 4, TN 5, MR 1, SA 2, AE 1, QA 1, OM 1,
BH 2, YE 2, JO 5, PS 4, LB 2, SY 6, IQ 5, SO 6, DJ 2, KW 0, KM 0,
US 9, GB 5, CA 5, AU 6, IN 11 (en+hi), ES 5, DE 8, TR 7, PK 6 (ur+en),
ID 5, BR 3, JP 1, plus general Arabic/English/world.
New installs get 1–3 region top sources pre-enabled; existing installs
keep their enabled set exactly (migration pins new defaults off).

Notable shipped additions: Cairo24/Sada El Balad/Veto/Al Borsa (EG),
LANA + Libya Alahrar + Libya Herald (LY), Dabanga AR/EN + Sudafax (SD),
Al3omk/Lakome (MA), Echourouk (DZ), Assabah/Kapitalis/La Presse (TN),
Tawary (MR), Asharq News + Arab News (SA), Gulf News (AE), Doha News
(QA), Times of Oman (OM, lenient-parse feed), Al Bilad + DT News (BH),
Aden Al Ghad + Yemen Monitor (YE), Ammon/Hala/Saraya/Jordan News (JO),
Safa/Al-Quds/Raya/PNN (PS), Al Jadeed (LB), Syria TV/Enab Baladi/
Al-Watan/North Press/Halab Today (SY), Alsumaria/Shafaq/Al-Mada/
Baghdad Today/Al Rasheed (IQ), SONNA so+en/Caasimada/Garowe/Shabelle/
Radio Dalsan (SO), ADI + La Nation (DJ), Fox/ABC/CBS/NBC/Politico/
Axios/Bloomberg/The Hill (US), Independent/Daily Mail/FT/Evening
Standard (GB), Global/Globe/National Post/CityNews (CA), SBS/SMH/
The Age/Guardian AU/7NEWS (AU), NDTV/Indian Express/HT/India Today/
Mint + BBC Hindi/Aaj Tak/Bhaskar/Amar Ujala (IN), El País/El Mundo/
ABC/La Vanguardia/20 Minutos (ES), Tagesschau/Spiegel/Zeit/DW/Welt/
Süddeutsche/Handelsblatt/n-tv (DE), Anadolu/TRT/Hürriyet/Sabah/
Cumhuriyet/Sözcü/Daily Sabah (TR), BBC Urdu/Express Urdu/Tribune/
Geo/Business Recorder (PK), Detik/Antara/CNN ID/Liputan6/Tribunnews
(ID), BBC Brasil/CNN Brasil/Metrópoles (BR).

No working RSS found (Google News edition + search topics cover them):
**Kuwait** (KUNA/Al Qabas/Al Anba/Al Rai/Al Jarida/Kuwait Times all
404/HTML/timeout) and **Comoros** (Al-Watwan site up, no feed;
others unreachable). **France**: native feeds (Le Monde, France Info,
RFI, Le Figaro, Libération…) unreachable from the build network
(proxy CONNECT 403) — not shipped unverified; Google News FR covers
it, and users can add French feeds as custom sources.

Notable rejections this round: Youm7 (still HTML), Shorouk (mobile
HTML to app UA), El Khabar (non-standard dateless), Sahara Media
(415 intermittent), Quds News Network (415 on recheck), Libya Akhbar
+ Sudan Akhbar (1 item), Tuniscope (1200 items/1.95 MB payload),
CNN/WSJ/RTVE/The News Intl (200 but years-stale), AP/Reuters
(403/401), Petra/Al Rai/Al Ghad/Roya/Jordan Times/INA/Ma'an/Al Akhbar
LB/L'Orient (403 bot-block from build egress — may work on-device,
add as custom source), SPA/WAM/KUNA (HTML fallback, no feed),
Al Arabiya/Sabq (403), WAFA (404, no feed advertised), NNA Lebanon
(feed ~3 months stale), Hiiraan/Goobjoog (404), Kompas/Tempo (403),
G1/Folha/UOL (unreachable from build network, unverified).
