# Sawt Masr · صوت مصر

An Egyptian daily voice-news app for Android. It collects the day's headlines
from Egyptian outlets, turns them into a short spoken bulletin in Egyptian
Arabic, and plays it in a Gemini voice. Audio-first, Arabic-first, and built to
be usable with TalkBack.

Package `com.sawtmasr.app` · minSdk 26 (Android 8.0+) · targetSdk 37 (Android 17)
· version 1.0.0 (versionCode 3).

## What it does

- **Daily briefing.** A WorkManager job runs at the time you pick, fetches the
  last 24 hours of news, removes duplicates across outlets, ranks the stories,
  and sends one notification with **اسمع** / **بعد ساعة** / **تخطي النهارده**.
- **Spoken script.** Gemini rewrites the selected stories into a presenter-style
  bulletin in Egyptian Arabic (or MSA), always naming the source, never
  inventing facts. Length follows the chosen 3 / 5 / 10 minutes.
- **Audio.** Speech is generated per chunk, cached, preloaded two chunks ahead
  and played gaplessly through Media3, with lock-screen, headset and audio-focus
  handling. Replay works offline from the cache.
- **Profiles.** صباح مصر · اقتصاد وفلوس · رياضة · خفيف من غير سياسة · مصر والعالم,
  plus your own saved profile, switchable from the home screen.
- **History.** Past briefings with their stories and audio, replay, delete, and a
  retention setting (7 / 14 / 30 / 90 days).
- **Home-screen widget** (Glance) showing today's briefing state.
- **Article extraction** for thin feeds: JSON-LD `articleBody`, then paragraphs,
  then the meta description.
- **Source health** in the source picker, keyword follow/block, governorate boost,
  custom RSS URLs.
- Dark mode and Material You dynamic color, Arabic type scale, TalkBack
  announcements for every error state.

## The API key

The app needs a Google AI Studio (Gemini) API key. Yours, not the app's:

1. Open <https://aistudio.google.com/apikey> and create a key.
2. Paste it during onboarding, or later in **⚙ الإعدادات → مفتاح Gemini API**.

The key is stored on the device only: AES-256-GCM under a non-exportable Android
Keystore key. It is never in the APK, never in this repository, and never sent
anywhere except Google. Billing for it is on your own Google account; the
settings screen shows a rough list-price estimate of what a briefing costs.

## Build

Requirements: JDK 21, Android SDK platform 37.2, build-tools 37.0.0.

```
./gradlew testDebugUnitTest        # 13 unit tests
./gradlew assembleDebug            # installable debug APK
./gradlew assembleRelease          # minified, shrunk release APK
```

Outputs land in `app/build/outputs/apk/`. Point Gradle at your SDK with
`local.properties` (`sdk.dir=...`) or `ANDROID_HOME`.

### Release signing

The repository holds no keystore and no passwords. To sign a release build,
provide the keystore and its values as Gradle properties in
`~/.gradle/gradle.properties` or as environment variables:

```
SAWT_STORE_FILE=/absolute/path/to/release.keystore
SAWT_STORE_PASSWORD=...
SAWT_KEY_ALIAS=...
SAWT_KEY_PASSWORD=...
```

Without them the release APK is built unsigned and debug builds use the standard
debug key. Use the same key for every build you distribute, or Android will
refuse to update over an installed copy.

## CI

`.github/workflows/build.yml` builds the debug and release APKs on every push to
`main`, every pull request, and on demand, and uploads them as the `sawtmasr-apks`
artifact. `.github/workflows/tests.yml` runs the unit tests on pull requests and
on demand. Dependabot checks Gradle dependencies and Actions weekly.

## News sources

Shipped presets, verified live on 2026-12-24: Masrawy (Egypt, economy, world),
Youm7 breaking, Al-Masry Al-Youm, Al Jazeera Arabic, and the Google News Egypt
edition (`hl=ar&gl=EG&ceid=EG:ar`) for general, sports and business as a fallback
layer. Al-Ahram and El Watan answered 403, Cairo24's RSS paths 404, and
Al-Shorouk's `/rss` returned HTML, so none of those are shipped; custom RSS URLs
are supported instead.

## Versions

Pinned in `gradle/libs.versions.toml`, latest stable as of 2026-12-23: AGP 9.5.3 ·
Gradle 9.9.4 · Kotlin and Compose compiler 2.5.0 · Compose BOM 2026.12.00 ·
compile/target SDK 37.2/37 · core-ktx 1.20.0 · activity-compose 1.13.1 ·
lifecycle 2.11.1 · WorkManager 2.12.0 · DataStore 1.3.0 · core-splashscreen 1.2.0 ·
Media3 1.11.2 · Glance 1.2.0 · jsoup 1.24.1 · OkHttp 5.5.1 · coroutines 1.11.0 ·
security-crypto 1.1.0 (legacy key migration only) · Java 21.

Release APK size: 3.55 MB with R8 minification and resource shrinking.

## Known limitations

- Notification next/previous need the app process alive to generate an adjacent
  chunk; preloaded chunks play regardless.
- History replay reuses cached audio; if the cache was cleared, the chunks are
  regenerated and need the key and a network.
- Android background timing is approximate. Xiaomi and Samsung battery savers
  can delay the daily notification; allow the app to run in the background.
- The v1.0.0 surfaces (voice preview, history, widget) were not live-tested with
  a real key in the build environment.

## License

Copyright (C) 2026 Makhlwf Mohammed. Licensed under the GNU General Public
License, version 3 or later. See [LICENSE](LICENSE).
