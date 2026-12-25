plugins {
    alias(libs.plugins.android.application)
    // No org.jetbrains.kotlin.android: AGP 9 provides built-in Kotlin.
    alias(libs.plugins.kotlin.compose)
}

// Release signing is never stored in this repository. Supply the keystore and
// its passwords as Gradle properties (in ~/.gradle/gradle.properties) or as
// environment variables:
//   SAWT_STORE_FILE  SAWT_STORE_PASSWORD  SAWT_KEY_ALIAS  SAWT_KEY_PASSWORD
// A plain clone, a pull request and CI build fine without them: release builds
// are then unsigned and debug builds use the standard debug key.
// Version comes from the release tag in CI (-PversionName / -PversionCode) and
// falls back to these defaults for a plain clone. versionCode must always go up
// for the in-app self-update to accept a new build: 2.0.2 -> 20002, which is
// above the 1.1.0 build (10100) already installed on people's phones.
val sawtVersionName: String = providers.gradleProperty("versionName").orNull ?: "2.0.2"
val sawtVersionCode: Int = (providers.gradleProperty("versionCode").orNull ?: "20002").toInt()

val sawtStorePath: String? = providers.gradleProperty("SAWT_STORE_FILE").orNull
    ?: System.getenv("SAWT_STORE_FILE")
val sawtStoreFile = sawtStorePath?.let { rootProject.file(it) }?.takeIf { it.isFile }
val sawtStorePassword: String? = providers.gradleProperty("SAWT_STORE_PASSWORD").orNull
    ?: System.getenv("SAWT_STORE_PASSWORD")
val sawtKeyAlias: String? = providers.gradleProperty("SAWT_KEY_ALIAS").orNull
    ?: System.getenv("SAWT_KEY_ALIAS")
val sawtKeyPassword: String? = providers.gradleProperty("SAWT_KEY_PASSWORD").orNull
    ?: System.getenv("SAWT_KEY_PASSWORD")

android {
    namespace = "com.sawtmasr.app"
    // Android 17 (API 37.2, latest stable minor SDK; Compose BOM 2026.12.00 needs >= 37.1)
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "com.sawtmasr.app"
        minSdk = 26
        targetSdk = 37
        versionCode = sawtVersionCode
        versionName = sawtVersionName
        vectorDrawables.useSupportLibrary = true
        // App UI is Arabic (with a little English); drop other library locales.
        resourceConfigurations += listOf("ar", "en")
    }

    signingConfigs {
        // Created only when a keystore is actually configured (see the top of
        // this file). Nothing secret lives in the repository.
        val keystore = sawtStoreFile
        if (keystore != null) {
            create("release") {
                storeFile = keystore
                storePassword = sawtStorePassword
                keyAlias = sawtKeyAlias
                keyPassword = sawtKeyPassword
            }
        }
    }

    buildTypes {
        release {
            // Optimized deliverable: R8 minification + obfuscation +
            // resource shrinking (full mode is the AGP 9 default).
            isMinifyEnabled = true
            isShrinkResources = true
            // null when no keystore is configured: the APK stays unsigned.
            signingConfig = signingConfigs.findByName("release")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    kotlin {
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21) }
    }
    buildFeatures { compose = true }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    lint { checkReleaseBuilds = false }
}

dependencies {
    val bom = platform(libs.androidx.compose.bom)
    implementation(bom)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.compose.ui)
    // Tooling/preview are debug-only; they must not ship in the release APK.
    debugImplementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)
    implementation(libs.jsoup)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.core.splashscreen)
    // Smallest Media3 modules that cover playback + session/notification.
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.security.crypto) // legacy key migration only (deprecated lib, final 1.1.0)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.junit)
    testImplementation(libs.org.json)
    testImplementation(libs.jsoup)
}

// In the build sandbox, localhost resolves to IPv6 first and the forked
// unit-test worker cannot connect back to Gradle; force IPv4 for tests.
tasks.withType<Test>().configureEach {
    jvmArgs("-Djava.net.preferIPv4Stack=true")
}
