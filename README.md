# Sawt Al-Akhbar (صوت الأخبار) · formerly Sawt Masr

A voice news app for Android. It collects headlines from the sources you pick,
turns them into a spoken bulletin in the language and dialect you choose, and
plays it in the voice you choose. Audio-first, Arabic-first, and built to be
usable with TalkBack.

Package `com.sawtmasr.app` · minSdk 26 (Android 8.0+) · targetSdk 37 (Android 17)
· version 2.0.2 (versionCode 20002).

Arabic user guide: [`docs/FRIEND_GUIDE.md`](docs/FRIEND_GUIDE.md) — send it with the APK.
Feed verification record: [`docs/FEED_TEST.md`](docs/FEED_TEST.md).

## What it does

- **Latest news.** Everything the enabled sources have just published, newest
  first, blocked keywords removed, near-duplicates collapsed. Each row is one
  TalkBack stop that opens the article inside the app, plus one labelled button
  that plays a voice summary of that single story.
- **Article reading.** Headline as a heading, text extracted from the page
  (JSON-LD → paragraphs → meta), split into short paragraphs for swiping, with
  listen / open-original / share actions.
- **Daily briefing.** A WorkManager job runs at the time (or two times) you
  pick, fetches the last day of news, clusters duplicates, and lets an AI editor
  pick and rank what matters. A notification arrives with اسمع / بعد ساعة /
  تخطي النهارده.
- **Spoken script.** Your summarizer rewrites the selected stories into a
  presenter-style bulletin that always names the source and never invents facts.
- **Audio.** Speech is generated per chunk, cached, preloaded and played
  gaplessly through Media3, with lock-screen, headset and audio-focus handling.
  Replay works offline from the cache.
- **Providers.** Summarizer and voice are independent: Gemini, OpenAI,
  OpenRouter, Groq, DeepSeek, Together, Mistral, Anthropic, Ollama / LM Studio
  locally, or any OpenAI-compatible endpoint; plus ElevenLabs and the Android
  device voice. Named profiles, a fallback chain, and editable prompts.
- **Sources.** A catalog of verified feeds grouped by country, Google News
  editions for 19 Arabic countries plus English, French, Spanish, German,
  Turkish, Urdu, Hindi, Indonesian and Portuguese, custom RSS/Atom, OPML
  import/export, keyword follow/block, per-source health.
- **Profiles and history.** Ready-made and custom briefing profiles; past
  briefings with their stories and audio, replay, delete, retention setting.
- **Home-screen widget** (Glance) showing today's briefing state.
- **Self-update.** The app reads `latest.json` from its own latest GitHub
  Release, downloads the APK, checks its SHA-256, and hands it to the system
  installer. A daily check notifies you; **الإعدادات → التحديثات** has a manual
  check, a read-only progress dialog, and an on/off switch.
- **Accessibility.** TalkBack headings on every screen, one merged stop per
  control with its spoken state, focus follows navigation and returns to the row
  you came from, large targets, no gesture-only actions, full transcript for
  every audio, and a Simple mode that hides the advanced settings without
  deleting them.
- Dark mode and Material You dynamic color, Arabic type scale, Arabic and
  English interface.

## The API key

Gemini needs a Google AI Studio key. Yours, not the app's:

1. Open <https://aistudio.google.com/apikey> and create a key.
2. Paste it during onboarding, or later in **الإعدادات → الملخّص**.

Keys are stored on the device only: AES-256-GCM under a non-exportable Android
Keystore key, one per provider. They are never in the APK, never in this
repository, and never sent anywhere except the provider you chose. Billing is on
your own account; the settings screen shows a rough usage estimate (priced only
where a real list price exists).

## Build

Requirements: JDK 21, Android SDK platform 37.2, build-tools 37.0.0.

```
./gradlew testDebugUnitTest        # unit tests
./gradlew assembleDebug            # installable debug APK
./gradlew assembleRelease          # minified, shrunk release APK
```

Outputs land in `app/build/outputs/apk/`. Point Gradle at your SDK with
`local.properties` (`sdk.dir=...`) or `ANDROID_HOME`.

### Release signing and publishing

The signing key is created once with `scripts/keystore.sh`, kept in a password
vault, and stored in the repository's Actions secrets — never in the tree:

| secret | value |
| --- | --- |
| `SAWT_KEYSTORE_BASE64` | `base64 -w0 release.keystore` |
| `SAWT_STORE_PASSWORD` | the keystore password |
| `SAWT_KEY_ALIAS` | `sawtmasr` |
| `SAWT_KEY_PASSWORD` | the same password |

To publish: `scripts/release.sh 2.0.2 "ملاحظات الإصدار"`. It tags the commit and
pushes the tag; `.github/workflows/release.yml` then builds the signed APK,
writes `latest.json` (`versionCode`, `versionName`, `apkUrl`, `sha256`, `size`,
`notes`) and creates the GitHub Release with both files. The app's updater reads
`https://github.com/makhlwf/SawtMasr/releases/latest/download/latest.json`, so
every release must bump `versionCode` — the tag decides it
(`1.1.0` → `10100`, `2.0.2` → `20002`).

`scripts/build.sh 2.0.2` builds and signs locally when the four `SAWT_*`
environment variables are set.

A build signed with a different key cannot install over an existing one: use the
same key for every distributed build.

### Signing by hand

The repository holds no keystore and no passwords. To sign a release build,
provide the keystore and its values as Gradle properties in
`~/.gradle/gradle.properties` or as environment variables:

```
SAWT_STORE_FILE=/absolute/path/to/release.keystore
SAWT_STORE_PASSWORD=...
SAWT_KEY_ALIAS=sawtmasr
SAWT_KEY_PASSWORD=...
```

Without them the release APK is built unsigned and debug builds use the standard
debug key.

## CI

`.github/workflows/build.yml` builds the debug and release APKs on every push to
`main`, every pull request, and on demand, and uploads them as the `sawtmasr-apks`
artifact. `.github/workflows/release.yml` publishes a signed release from a tag.
`.github/workflows/tests.yml` runs the unit tests on pull requests and on demand.
Dependabot checks Gradle dependencies and Actions weekly.

## Updating from an older version

- **From v1.1.0 / v1.0.0 / v0.2.0:** install `SawtAkhbar-2.0.2.apk` over it —
  same package and signing key, saved keys, settings and history preserved.
  Existing installs stay in Arabic, with their region, dialect, curated sources
  and Advanced mode exactly as configured; the expanded source catalog does not
  switch anything on behind your back.
- **From v0.1.0:** uninstall first (that build used a debug key), losing saved
  key and settings.
- **From a build of this source that was signed with another key:** uninstall
  first; Android refuses to install over a different signature.

## News sources

Shipped presets were fetched live on 2026-12-25 and returned valid fresh items;
see [`docs/FEED_TEST.md`](docs/FEED_TEST.md) for the per-feed record. Kuwait and
the Comoros have no working public RSS and are covered by Google News. Al-Ahram
and El Watan answer 403, Cairo24's RSS paths 404, Al-Shorouk returns HTML, so
none of those are shipped; custom RSS URLs are supported instead.

## Versions

Pinned in `gradle/libs.versions.toml`, latest stable as of 2026-12-23:
AGP 9.5.3 · Gradle 9.9.4 · Kotlin/Compose compiler 2.5.0 · Compose BOM
2026.12.00 (Material3 1.5.0, material-icons-extended) · compile/target 37.2/37 ·
core-ktx 1.20.0 · activity-compose 1.13.1 · lifecycle 2.11.1 · WorkManager
2.12.0 · DataStore 1.3.0 · core-splashscreen 1.2.0 · Media3 1.11.2 · Glance 1.2.0
(latest stable; 1.3.0 is alpha) · jsoup 1.24.1 · security-crypto 1.1.0 (legacy
migration only) · OkHttp 5.5.1 · coroutines 1.11.0 · Java 21.

## APK size

v2.0.2: about 3.6 MB (R8 minify + resource shrink). No image loading: story
thumbnails are parsed but not downloaded, to stay lean and audio-first.

## Tests

Unit tests in `app/src/test`, run by `.github/workflows/tests.yml` and
`./gradlew testDebugUnitTest`: feed parsing (including image extraction and
Arabic dates), dedupe and merge, latest-news ordering/dedupe/block/cap, article
extraction (JSON-LD / paragraphs / meta), WAV and TTS request shapes, provider
wire formats, prompt templating, settings export/import without keys, error-log
scrubbing, the Arabic/English string-completeness check, and the update-manifest
parser.

## Known limitations

- Provider calls are unit-tested against fixture JSON, not live-tested here:
  first on-device checks are one non-Gemini summarizer, one non-Gemini voice
  (including the Android device voice), and one non-Egypt region.
- No on-device TalkBack pass from the build environment; the design is described
  in the release notes.
- Some small Google News Arabic editions return a generic front page; article
  extraction quality varies by publisher.
- Notification next/previous need the app process alive to generate an adjacent
  chunk; preloaded chunks play regardless.
- Android background timing is approximate. Xiaomi and Samsung battery savers
  can delay the daily notification; allow the app to run in the background.

## License

Copyright (C) 2026 Makhlwf Mohammed. Licensed under the GNU General Public
License, version 3 or later. See [LICENSE](LICENSE).
