import java.security.MessageDigest
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.aboutlibraries)
}

android {
    namespace = "com.phoneuse"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.phoneuse"
        minSdk = 30
        targetSdk = 36
        versionCode = 10
        versionName = "0.0.10"
        // Phones only (64- and 32-bit ARM): the on-device voice brings native libraries for every ABI otherwise.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    // The release key stays outside the repository: in ~/.openphoneuse/keystore.properties on the maintainer's
    // machine, or in RELEASE_* environment variables in the release workflow. A build without either stays unsigned.
    val releaseKeys = Properties().apply {
        val file = File(System.getProperty("user.home"), ".openphoneuse/keystore.properties")
        if (file.isFile) file.inputStream().use { load(it) }
        mapOf(
            "storeFile" to "RELEASE_STORE_FILE",
            "storePassword" to "RELEASE_STORE_PASSWORD",
            "keyAlias" to "RELEASE_KEY_ALIAS",
            "keyPassword" to "RELEASE_KEY_PASSWORD",
        ).forEach { (key, env) -> System.getenv(env)?.takeIf { it.isNotEmpty() }?.let { setProperty(key, it) } }
    }
    signingConfigs {
        if (releaseKeys.isNotEmpty()) create("release") {
            storeFile = file(releaseKeys.getProperty("storeFile"))
            storePassword = releaseKeys.getProperty("storePassword")
            keyAlias = releaseKeys.getProperty("keyAlias")
            keyPassword = releaseKeys.getProperty("keyPassword")
        }
    }
    // A fixed debug-only key (the standard public "android" password), so every debug build, on any machine or on
    // CI, installs over the last one. It signs test builds only and is never used for a release.
    signingConfigs.getByName("debug") {
        storeFile = file("demo-debug.p12")
        storeType = "PKCS12"
        storePassword = "android"
        keyAlias = "androiddebugkey"
        keyPassword = "android"
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        // User-facing text follows the device language (i18n/Lang); tests pin it to Korean.
        unitTests.all {
            it.systemProperty("user.language", "ko")
            it.systemProperty("user.country", "KR")
        }
    }
    // Compressed dex keeps the download small enough to attach to an email (about 75MB uncompressed).
    packaging {
        dex { useLegacyPackaging = true }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

// sherpa-onnx (Apache-2.0) runs the on-device natural voice. Its Android library is published as a release file,
// not on a Maven repository, so it is fetched once, checked against its SHA-256, and kept out of git.
val sherpaAar = rootProject.file("third_party/sherpa-onnx-2.0.4.aar")
if (!sherpaAar.isFile) {
    sherpaAar.parentFile.mkdirs()
    val part = File(sherpaAar.path + ".part")
    uri("https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-2.0.4.aar").toURL().openStream().use { input ->
        part.outputStream().use { input.copyTo(it) }
    }
    val sha = MessageDigest.getInstance("SHA-256").digest(part.readBytes()).joinToString("") { "%02x".format(it) }
    check(sha == "1a0408dd0b315e20c2f7a340476c56e5581e923f44e0dc38e9f7750640905efc") { "sherpa-onnx download does not match its checksum" }
    check(part.renameTo(sherpaAar)) { "could not store sherpa-onnx" }
}

dependencies {
    implementation(files(sherpaAar))
    implementation("org.apache.commons:commons-compress:1.27.1")
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.text.google.fonts)
    implementation(libs.activity.compose)
    implementation(libs.fragment) // A library brings 1.1.0, too old for registerForActivityResult (release lint).
    implementation(libs.coroutines.android)
    implementation(libs.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.datastore.preferences)
    implementation(libs.lifecycle.runtime)
    implementation(libs.lifecycle.service)
    implementation(libs.savedstate)
    implementation(libs.exifinterface)
    implementation(libs.osmdroid)
    implementation(libs.window)
    // Place routines: geofences (Galaxy phones have Play services; without them place routines are off).
    implementation(libs.play.services.location)
    // Home-screen widgets (widget/): Glance, and WorkManager for the Today brief's background refresh.
    implementation(libs.glance.appwidget)
    implementation(libs.glance.material3)
    implementation(libs.work.runtime)
    // Claude (Anthropic API key). Its Jackson Kotlin module needs kotlin-reflect at the compiler's version.
    implementation(libs.anthropic.java)
    implementation(libs.kotlin.reflect)

    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    // Runs the chat.db schema and its FTS queries on real SQLite in JVM tests.
    testImplementation(libs.sqlite.jdbc)
}
