# Egypt Daily Voice News — App Plan

Working names: **Sawt Masr (صوت مصر)**, **Nashret El Youm (نشرة اليوم)**, **Daily Brief Egypt**

## Vision
A personal daily news briefing for Egypt: every morning the app quietly collects the latest local headlines from sources the user trusts, removes duplicates, writes a short spoken bulletin, sends one notification, and when the user taps Listen it reads the bulletin in a Gemini voice the user chose. Audio-first, Arabic-first, fully usable with TalkBack.

## Core experience
1. Onboarding: choose country (Egypt default), language style (Egyptian Arabic or Modern Standard Arabic), categories, sources, briefing length (3 / 5 / 10 minutes), delivery time, Gemini voice (with preview), and paste a personal Google AI Studio / Gemini API key.
2. Daily job (WorkManager, around the chosen time): fetch feeds, filter to the last 24 hours, deduplicate the same story across outlets, rank by category/source priority, save headlines locally, send ONE notification: “Your morning briefing is ready — 12 stories, about 5 minutes.” Actions: Listen, Snooze 1 hour, Skip today.
3. Listening screen: big play/pause, next/previous story, speed control, story chapters with source name and time, transcript highlighting the current story, “open original article” link, save/share story.
4. Audio is generated when the user presses play (saves API quota if they skip a day), story by story, and cached so replay is instant and works offline. Optional setting: pre-generate on Wi-Fi while charging.

## News sources — how choosing works
Three layers, in order of preference:

### 1. Direct publisher RSS (primary, free, localized)
Preset Egyptian Arabic sources with category feeds, each toggleable:
- Masrawy (مصراوي) — Egypt, governorates, economy, sports, accidents, world feeds
- Youm7 (اليوم السابع) — section feeds
- Al-Masry Al-Youm, Al-Ahram, Al-Shorouk, El Watan, Cairo24, Sada El Balad (add after feed verification)
- YallaKora for sports, if wanted
Users can also add any custom RSS URL. Known quirks to handle: some Egyptian feeds return malformed XML or 403 to certain clients, so the parser must be tolerant, send a normal user-agent, and fall back gracefully per-source without breaking the whole briefing.

### 2. Google News Egypt edition (discovery/fallback)
Arabic Egypt edition feeds (hl=ar, gl=EG, ceid=EG:ar) for top stories, topics (Nation, Business, Sports, Technology, Health, Entertainment), place feeds (e.g. Cairo, Alexandria), and keyword searches (e.g. “الدولار”, “الأهلي”, a governorate name). Gives headlines + source + link only, no article body, and is undocumented, so it is a fallback/discovery layer, not the only source.

### 3. Paid news API (only if this becomes a public product)
GNews (country=eg, lang=ar) is the best-value option found; free tiers of news APIs are delayed/non-commercial, so they do not fit a real daily product. Not needed for a personal/friends APK.

### Source picker UX
- Preset packs: “Egypt essentials” (Masrawy + Youm7 + Al-Masry Al-Youm), “Economy focus”, “Sports focus”, “Light / no politics”.
- Per-source toggles, per-category toggles, keyword follows and keyword blocks, governorate picker for local news.
- Trust order: user ranks favourite sources; when the same story appears everywhere, the highest-ranked source is the one named in the bulletin.

## Turning headlines into a bulletin
- Collect title + summary/description + source + time + link. Do not read full articles aloud verbatim (copyright and length); Gemini (text model, same API key) rewrites the selected items into a spoken script in the user's chosen Arabic style, grouped: Egypt first, then economy, sports, world, with transitions like a radio presenter, always naming the source (“بحسب مصراوي…”).
- Script rules: only facts present in the items, no invented details, numbers/dates/currency written the way they should be pronounced, short sentences, total length matched to the chosen minutes.
- Deduplication: normalize Arabic titles (strip diacritics/punctuation), fuzzy-match across sources, keep one version per story.

## Gemini voice
- User pastes their own Gemini API key; it is stored encrypted on-device (Android Keystore) and never sent anywhere except Google. No account, no backend, no key in the APK.
- TTS model choice in settings: Flash-Lite TTS for cheap/fast daily use, Flash TTS for best quality. Current models support Egyptian Arabic and Standard Arabic, prebuilt voices plus voice design/replication where available.
- Voice picker: list of prebuilt voices with one-tap Arabic preview (“أهلاً بيك في نشرة النهارده”), plus style instructions (calm presenter, energetic, deep/serious) and speaking speed.
- Generate per-story audio chunks (better caching, chapter skipping, and retry if one chunk fails), store as local audio files with the transcript.
- Cost control: show estimated usage, cache aggressively, never regenerate the same story+voice, warn before long briefings. TTS is billed per token on the user's key after free-tier limits.

## Android tech
- Kotlin, Jetpack Compose, Material 3, Arabic RTL-first UI with English option.
- WorkManager for the daily fetch+notify job (survives reboot; exact minute is not guaranteed by Android, so schedule a window around the chosen time and offer an optional exact-alarm permission for people who want it sharp).
- Room for stories/briefings/history, DataStore for settings, OkHttp + tolerant RSS/XML parser, Media3 (ExoPlayer + media session) for background playback, lock-screen and headset controls.
- Accessibility: TalkBack labels on everything, huge touch targets, voice-friendly flows, works fully without looking at the screen after the notification.
- Min Android version: decide at build time (suggest API 26+); test on the POCO X5 Pro and an Egyptian-market Samsung/Xiaomi for battery-killer behaviour, with an in-app guide to allow background activity if notifications are late.

## Screens
Today (briefing + player), Stories (list with sources), Sources & categories, Voice & API key, Schedule, History, Settings.

## Build phases
1. **Prototype APK:** Masrawy + Youm7 feeds, dedupe, Gemini script + one voice, manual “generate today's briefing”, player. Prove the feed parsing and Arabic voice quality.
2. **Daily product:** onboarding, source/category/keyword picker, WorkManager schedule + notification actions, voice picker with previews, caching/offline, history, TalkBack pass.
3. **Polish:** Google News fallback + place/keyword feeds, custom RSS, pre-generate on Wi-Fi, widgets, share briefing audio, Play Store AAB if wanted.

## Risks / things to verify in the prototype
- Feed reliability and XML quirks per Egyptian source; article summaries may be short, so script quality depends on headline+description richness.
- Gemini free-tier limits and TTS pricing on the user's key; Egyptian-dialect pronunciation quality per voice (test names, numbers, football clubs).
- Background notification timing on Xiaomi/Samsung battery management.
- Copyright: summarize in our own words, attribute, link to originals; no full-text republication.

## Agreed architecture (2026-12-23)
Two separate AI stages, never raw articles into TTS:
1. **Summarizer LLM** — latest Flash or cheapest Flash-Lite model (user-selectable: Auto-cheapest, Latest Flash, or a specific model). It receives cleaned article text and produces a structured spoken script (JSON: intro, per-story headline + summary + source + transition, outro), in the user's dialect/style/length. Structured output is validated; numbers, dates, currency and names are normalized for pronunciation; no facts beyond the source items.
2. **TTS** — receives only the finished script chunks plus voice/style settings. It never sees raw articles, HTML, or instructions mixed into the transcript.

Everything is customizable with sensible defaults, because different users want different briefings:
- Sources, categories, keywords (follow/block), governorate/city, source ranking, custom RSS, Google News fallback on/off
- Schedule: days, time, snooze, exact-alarm opt-in, pre-generate on Wi-Fi/charging
- Briefing: length in minutes or story count, dialect (Egyptian/MSA), tone (formal presenter, friendly, energetic), category order, include/exclude intro/outro, weather or prayer-time segment later
- Models: summarizer model, TTS model, voice, speaking style, speed; cost saver mode (cheapest models, shorter script, generate on play)
- Player: autoplay on notification tap, skip silence, speed, chapter behaviour, offline cache size, history retention
- Profiles/presets: save multiple setups (e.g. “Morning Egypt”, “Sports only”, “Economy”) and switch with one tap

## Parser plan — best effort per source
Pipeline per source: fetch → repair → parse feed → normalize → enrich → dedupe → rank.
- **Fetch:** OkHttp with browser-like user-agent, gzip, conditional requests (ETag/Last-Modified), timeouts, retry with backoff, per-source rate limits.
- **Repair:** detect charset (UTF-8/Windows-1256), strip invalid XML characters, fix undeclared HTML entities, handle truncated documents by salvaging complete items.
- **Feed parse:** RSS 2.0, RSS 1.0/RDF, Atom; content:encoded, media thumbnails, categories, GUIDs, Arabic/English date formats and timezones.
- **Enrich (only for selected stories):** open the article page and extract clean text with layered fallbacks — JSON-LD NewsArticle body, OpenGraph/meta description, Readability-style extraction with jsoup, then site-specific adapters for Masrawy/Youm7/etc. Strip ads, related-links, photo captions and boilerplate; cap text sent to the LLM.
- **Normalize/dedupe:** canonical URLs (strip tracking params), Arabic title normalization (diacritics, ة/ه, ي/ى, numerals), fuzzy title matching + shared-entity checks to cluster the same story across outlets, keep the user's highest-ranked source.
- **Source health:** track success rate, freshness and item quality per feed; auto-demote broken feeds, show health in the source picker, fall back to Google News Egypt edition for a category whose direct feeds all fail.
- **Tests:** saved fixture feeds/pages per source (including the broken-XML cases), parser unit tests, and a “source check” screen that live-tests every preset feed before release.

## Decisions needed from the friend
Defaults will cover all of these; his answers only set his starting profile.
1. Egyptian dialect or Modern Standard Arabic for the bulletin?
2. What time should the notification arrive, and how long should the briefing be?
3. Which categories: politics, economy/dollar, sports (which club?), governorate/local, entertainment, tech?
4. Favourite/trusted sources, and any sources to exclude?
5. Voice preference: male/female, calm presenter or energetic?
6. Personal APK for friends, or a public Play Store app later? (Changes source licensing and whether BYOK stays.)

## Build status (2026-12-24)
**v0.2.0-prototype** built and delivered: `SawtMasr-prototype.apk`
(2,704,920 B ≈ 2.70 MB, com.sawtmasr.app, versionCode 2, minSdk 26, targetSdk 37,
SHA-256 c1f350242fc16ec7612547743b633a68f31ea46784c00dd04dac7ba18087a795).
Optimized R8 release build — down from v0.1.0's 10.64 MB (−74.6%) with more
functionality. Signing key changed (v0.1.0 debug keystore lost): uninstall
v0.1.0 before installing v0.2.0; API key/settings must be re-entered.
Latest stable stack (Dec 2026): AGP 9.5.3 (built-in Kotlin), Gradle 9.9.4,
Kotlin/Compose compiler 2.5.0, Compose BOM 2026.12.00 (Material3 1.5.0),
compileSdk 37.2/targetSdk 37, core-ktx 1.20.0, activity-compose 1.13.1,
lifecycle 2.11.1, WorkManager 2.12.0, DataStore 1.3.0, splashscreen 1.2.0,
Media3 1.11.2, OkHttp 5.5.1, coroutines 1.11.0, Java/Kotlin 21.
Added in v0.2.0: full dark mode (Material You dynamic color, system/light/dark
setting), edge-to-edge, predictive back, SplashScreen API, adaptive+monochrome
icon, Media3 ExoPlayer/MediaSessionService playback (background/lock-screen/
notification/headset), app shortcuts, share transcript, per-app locale config,
DataStore settings, Keystore AES-GCM key storage (security-crypto deprecated,
migration only). User-feedback fixes: audio preloading (first two chunks after
generation, always two ahead during playback, gapless playlist, per-chunk
ready state + retry), TTS style no longer spoken (`speechMetadata.style`,
transcript-only `text`, cache versioned), TalkBack milestone/completion
announcements + haptics + background completion notification, dedicated
Settings screen. Unit tests 7/7 pass. Gemini calls still not live-tested
(no key in build env). Details: `android/README.md`.
Toolchain in `~/workspace/android-toolchain` (Temurin JDK 21.0.13.1,
Gradle 9.9.4, SDK 37.2/build-tools 37.0.0; sandbox builds run Gradle
in-process via `gradle-inprocess.sh`).

## Status — v1.0.0 FINAL (2026-12-24)
Built and delivered as `SawtMasr.apk` (versionCode 3, 3,554,313 B, R8 release,
same signing key as v0.2.0 → updates in place). UI redesign (teal/amber
identity, hero card, player card, chapters, skeleton/empty states), onboarding,
voice preview, history with retention, profiles (5 built-in + custom), article
extraction (jsoup JSON-LD/paragraph/meta), keyword follow/block + governorate,
source health, Glance widget, notification Listen/Snooze/Skip, share audio +
transcript, usage estimate, Arabic errors. Sources live-verified 2026-12-24:
Masrawy Egypt/economy/world, Youm7, Al-Masry Al-Youm, Al Jazeera, Google News
Egypt Arabic (general/sports/business). Al-Ahram/El Watan (403), Cairo24 (404),
Al-Shorouk (HTML only) not shipped — no working public RSS. Tests 13/13 pass.
Friend guide: `FRIEND_GUIDE.md` (Egyptian Arabic). Deferred: remote story
thumbnails (parsed, not downloaded — size/audio-first), public Play release.
