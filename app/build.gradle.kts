import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

/**
 * Client API keys are read from `local.properties` (git-ignored), a Gradle property, or an
 * environment variable — never from a tracked file. See docs/P2.3.1_MAP_LAYER_SWITCHER.md for the
 * exposure and licensing consequences of embedding a MapTiler key in the APK.
 */
val localPropertiesFile = rootProject.file("local.properties")

val localProperties = Properties().apply {
    if (localPropertiesFile.exists()) localPropertiesFile.inputStream().use { load(it) }
}

fun clientKey(name: String): String =
    (providers.gradleProperty(name).orNull
        ?: localProperties.getProperty(name)
        ?: providers.environmentVariable(name).orNull)
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?: ""

fun escapedBuildConfigString(value: String): String =
    "\"${value.replace("\\", "\\\\").replace("\"", "\\\"")}\""

val maptilerApiKey = clientKey("MAPTILER_API_KEY")
val geoapifyApiKey = clientKey("GEOAPIFY_API_KEY")

/**
 * Base URL of the local WanderLens AI backend. Optional: when blank, the app probes the standard
 * emulator host (`10.0.2.2`) and then device loopback (`127.0.0.1`, for `adb reverse`).
 *
 * No AI provider credential is ever placed in the APK — the backend owns Gemini and Groq keys.
 */
val aiBackendBaseUrl = clientKey("AI_BACKEND_BASE_URL")

/**
 * The key is resolved during configuration, so Gradle would not otherwise notice a change to
 * `local.properties`. Declaring it as an input keeps the generated `BuildConfig` in sync instead
 * of silently keeping a stale (empty) value.
 */
tasks.matching { it.name.startsWith("generate") && it.name.endsWith("BuildConfig") }.configureEach {
    inputs.files(localPropertiesFile).withPropertyName("wanderlensLocalProperties").optional()
}

android {
    namespace = "com.deradoesstuff.wanderlens"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.deradoesstuff.wanderlens"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("String", "MAPTILER_API_KEY", escapedBuildConfigString(maptilerApiKey))
        buildConfigField("String", "GEOAPIFY_API_KEY", escapedBuildConfigString(geoapifyApiKey))
        buildConfigField("String", "AI_BACKEND_BASE_URL", escapedBuildConfigString(aiBackendBaseUrl))
    }
    buildTypes {
        debug {
            // Local development backend over plain HTTP; debug-only network config allows loopback.
            isMinifyEnabled = false
        }
        release {
            // Release keeps cleartext blocked by the default network security config.
            isMinifyEnabled = false
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // Exported schemas are the migration baseline for every later version bump.
    ksp {
        arg("room.schemaLocation", "$projectDir/schemas")
        arg("room.generateKotlin", "true")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    // Room tests need the real framework SQLite, so they run under Robolectric on the JVM.
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}
kotlin { jvmToolchain(21) }
dependencies {
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.navigation.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.maplibre.android)
    implementation(libs.play.services.location)
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.datastore.preferences)
    // P6.1/P6.2: CameraX preview + capture, Photo Picker, EXIF orientation.
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    implementation(libs.exifinterface)
    // P9: local-first persistence. Room + KSP, observed through Flow.
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    // P10 UI: destination photos. `coil` (not only coil-compose) supplies the OkHttp network
    // fetcher; without it an https:// image has no loader and silently shows the error slot.
    implementation(libs.coil)
    implementation(libs.coil.compose)
    debugImplementation(libs.compose.tooling)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    // Robolectric-free Room testing: the JVM variant runs the real SQLite via Room's
    // in-memory database, so DAO and transaction rules are proven without a device.
    testImplementation(libs.room.testing)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.robolectric)
}
