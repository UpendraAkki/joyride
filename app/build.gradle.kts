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
        // The ID every store and phone knows the app by. It can never change once a store has published it.
        applicationId = "bot.thee.dothis"
        minSdk = 30
        targetSdk = 36
        versionCode = 14
        versionName = "1.0.2"
        // Our server. Only the screen check (bench/screens) builds with another one: a stand-in on its own machine.
        val hostedBase = providers.gradleProperty("hostedBase").getOrElse("https://api.thee.bot/v1/")
        buildConfigField("String", "HOSTED_BASE", "\"$hostedBase\"")
        // Which store the build is for ("site", "samsung", "play"…), to see where people come from.
        val store = providers.gradleProperty("store").getOrElse("test")
        buildConfigField("String", "STORE", "\"$store\"")
        // Counting the steps people get to (com.phoneuse.stats), in the owner's Google Analytics. Only a build that is
        // given the project's key counts; the key is in the repository's secrets, never in the code. The rest are plain
        // addresses, which every copy of an app carries.
        val countingKey = providers.gradleProperty("googleAnalyticsKey").getOrElse("")
        buildConfigField("boolean", "COUNTS", "${countingKey.isNotEmpty()}")
        if (countingKey.isNotEmpty()) {
            resValue("string", "google_api_key", countingKey)
            resValue("string", "google_app_id", "1:945844827103:android:673dbee232c97489baca6a")
            resValue("string", "gcm_defaultSenderId", "945844827103")
            resValue("string", "project_id", "dothis-bot")
        }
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
        // The developer's own steps say nothing about people.
        debug { buildConfigField("boolean", "COUNTS", "false") }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
        // What testers install: the release build, signed with the public test key. Android runs a debug build several
        // times slower and without its precompiled code, so that is no way to judge smoothness or what shrinking does.
        create("demo") {
            initWith(getByName("release"))
            // With -PtestCopy, its own app ("DoThis test"): installs next to the one from the website, whose data it leaves alone.
            if (providers.gradleProperty("testCopy").isPresent) applicationIdSuffix = ".test"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
        // To install and look around on a phone that blocks downloaded apps with Accessibility: without the Accessibility
        // and notification access services (src/nocontrol/AndroidManifest.xml), so tasks can't tap, type or scroll.
        create("nocontrol") {
            initWith(getByName("demo"))
            matchingFallbacks += "release"
        }
    }

    if (providers.gradleProperty("testCopy").isPresent) sourceSets.getByName("demo").res.srcDir("src/testCopy/res")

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
    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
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
    implementation(libs.billing)
    // Counting steps (stats/): Google Analytics, with nothing for ads (AndroidManifest.xml).
    implementation(libs.firebase.analytics)
    // Claude (Anthropic API key). Its Jackson Kotlin module needs kotlin-reflect at the compiler's version.
    implementation(libs.anthropic.java)
    implementation(libs.kotlin.reflect)

    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    // Runs the chat.db schema and its FTS queries on real SQLite in JVM tests.
    testImplementation(libs.sqlite.jdbc)
}
