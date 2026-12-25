// In the build sandbox, direct Java HTTPS to Maven Central is blocked by the egress
// proxy, so builds there set SAWT_LOCAL_MAVEN=1 to use a local caching proxy.
// Normal machines (Android Studio etc.) use the standard repositories.
pluginManagement { repositories {
    if (System.getenv("SAWT_LOCAL_MAVEN") == "1") {
        maven { url = uri("http://127.0.0.1:18081/google"); isAllowInsecureProtocol = true }
        maven { url = uri("http://127.0.0.1:18081/central"); isAllowInsecureProtocol = true }
        maven { url = uri("http://127.0.0.1:18081/portal"); isAllowInsecureProtocol = true }
    } else { google(); mavenCentral(); gradlePluginPortal() }
} }
dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        if (System.getenv("SAWT_LOCAL_MAVEN") == "1") {
            maven { url = uri("http://127.0.0.1:18081/google"); isAllowInsecureProtocol = true }
            maven { url = uri("http://127.0.0.1:18081/central"); isAllowInsecureProtocol = true }
        } else { google(); mavenCentral() }
    } }
rootProject.name = "SawtMasr"
include(":app")
