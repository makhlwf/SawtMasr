plugins {
    alias(libs.plugins.android.application) apply false
    // AGP 9 has built-in Kotlin support; org.jetbrains.kotlin.android must
    // NOT be applied anymore (it fails the build). The Compose compiler
    // plugin is still applied in :app.
    alias(libs.plugins.kotlin.compose) apply false
}
