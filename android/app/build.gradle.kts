import java.net.URI
import java.util.Properties

plugins {
    id("com.android.application") version "9.2.0"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10"
}

val local = Properties().apply {
    rootProject.file("local.properties").takeIf { it.isFile }?.inputStream()?.use { load(it) }
}
val debugUrl = providers.gradleProperty("portal.debugBaseUrl").orNull
    ?: local.getProperty("portal.debugBaseUrl")
    ?: ""
val releaseUrl = providers.gradleProperty("portal.releaseBaseUrl").orNull
    ?: local.getProperty("portal.releaseBaseUrl").orEmpty()
require(releaseUrl.isEmpty() || URI(releaseUrl).let {
    it.scheme == "https" && it.host != null && it.rawUserInfo == null &&
        it.rawQuery == null && it.rawFragment == null && it.rawPath in listOf("", "/")
}) { "portal.releaseBaseUrl must be an HTTPS origin" }
val endpoint = URI(debugUrl)
require(debugUrl.isEmpty() || endpoint.scheme in listOf("http", "https") && endpoint.host != null &&
    endpoint.rawUserInfo == null && endpoint.rawQuery == null && endpoint.rawFragment == null &&
    endpoint.rawPath in listOf("", "/")) { "portal.debugBaseUrl must be an HTTP(S) origin" }
val migrateDebugEndpoint = providers.gradleProperty("portal.migrateDebugEndpoint").orNull?.toBooleanStrict() ?: false
require(!migrateDebugEndpoint || endpoint.scheme == "https") {
    "portal.migrateDebugEndpoint requires an HTTPS portal.debugBaseUrl"
}

android {
    namespace = "com.community.portal.android"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.community.portal.android"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("boolean", "MIGRATE_SAVED_ENDPOINT", "false")
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    lint {
        lintConfig = file("lint.xml")
        abortOnError = true
        warningsAsErrors = false
    }
    buildTypes {
        debug {
            buildConfigField("String", "BASE_URL", "\"${endpoint.toASCIIString().trimEnd('/')}\"")
            buildConfigField("boolean", "MIGRATE_SAVED_ENDPOINT", migrateDebugEndpoint.toString())
        }
        release {
            buildConfigField("String", "BASE_URL", "\"${URI(releaseUrl).toASCIIString().trimEnd('/')}\"")
        }
    }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.05.00"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
}
