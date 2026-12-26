import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.ksp)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.fahadali.lumora"
    compileSdk {
        // 37.2: Compose 1.14.0-alpha03's AARs
        // declare minCompileSdk 37.2.
        version = release(37) { minorApiLevel = 2 }
    }

    /**
     * One APK per ABI instead of one ~90 MB APK carrying every architecture: a phone downloads
     * about half as much. The universal APK is still built, as the "if unsure" download and as
     * what `installDebug` and the tests use. 32-bit x86 is left out on purpose: libtorrent4j has
     * no build for it, so torrents never worked there anyway.
     */
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = true
        }
    }

    defaultConfig {
        applicationId = "com.fahadali.lumora"
        minSdk = 26
        targetSdk = 36
        // CI release builds pass -PversionCode=<run number> -PversionName=<tag>.
        versionCode = (project.findProperty("versionCode") as String?)?.toInt() ?: 1
        versionName = (project.findProperty("versionName") as String?) ?: "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Trakt / Simkl app keys (Settings > Sources > Accounts) from local.properties, never
        // committed: trakt.clientId, trakt.clientSecret, simkl.clientId. Without them the account
        // rows say "Not set up in this build".
        val local = Properties().apply {
            rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
        }
        fun key(name: String) = "\"" + local.getProperty(name, "").replace("\"", "") + "\""
        buildConfigField("String", "TRAKT_CLIENT_ID", key("trakt.clientId"))
        buildConfigField("String", "TRAKT_CLIENT_SECRET", key("trakt.clientSecret"))
        buildConfigField("String", "SIMKL_CLIENT_ID", key("simkl.clientId"))
    }

    // Two apps from one codebase: the touch app (phone / tablet / Fold) and a separate
    // remote-first Android TV app (src/tv: its own screens, same data layer and player).
    flavorDimensions += "device"
    productFlavors {
        create("phone") {
            dimension = "device"
        }
        create("tv") {
            dimension = "device"
            applicationIdSuffix = ".tv"
            versionNameSuffix = "-tv"
        }
    }

    // Play upload key: keystore.properties (gitignored) next to settings.gradle.kts:
    //   storeFile=../lumora-upload.jks  storePassword=…  keyAlias=upload  keyPassword=…
    // Without it, release builds are simply unsigned (debug builds are unaffected).
    val keystoreProps = Properties().apply {
        rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
    }
    signingConfigs {
        // CI: the team's shared debug key (secret DEBUG_KEYSTORE_B64), so every CI debug build
        // updates the last one. Locally the default ~/.android/debug.keystore is used.
        System.getenv("LUMORA_DEBUG_KEYSTORE")?.takeIf { File(it).exists() }?.let { ks ->
            getByName("debug") {
                storeFile = File(ks)
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
        if (!keystoreProps.isEmpty) create("release") {
            storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
            storePassword = keystoreProps.getProperty("storePassword")
            keyAlias = keystoreProps.getProperty("keyAlias")
            keyPassword = keystoreProps.getProperty("keyPassword")
        }
    }

    buildTypes {
        /**
         * A debug build is its OWN app: `com.fahadali.lumora.debug`, labelled "Lumora debug". It
         * sits beside the release one on the same phone instead of fighting it (2026-12-20: the
         * owner is on the release build from the Release page, and a debug APK can never install
         * over it - the release key and the shared debug key are different identities). Its
         * settings, downloads and profiles are its own, as they are for any other package.
         */
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            manifestPlaceholders["appLabel"] = "Lumora debug"
        }
        release {
            manifestPlaceholders["appLabel"] = "@string/app_name"
            signingConfigs.findByName("release")?.let { signingConfig = it }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        // "fast": release's optimisations (R8, not debuggable) signed with the shared debug key, so it
        // installs over a debug build on the test phone. For judging speed: debug builds are slow.
        create("fast") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            // Same app as the debug build (same key, same id): a fast build replaces it, and both
            // stay out of the release build's way.
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-fast"
            manifestPlaceholders["appLabel"] = "Lumora debug"
            // Profileable from the shell (W5): `dumpsys gfxinfo`, Perfetto and simpleperf on a build
            // that runs like a release one. Judge it after `cmd package compile -f -m speed-profile`.
            isProfileable = true
        }
    }

    // The test builds' own icon (src/debug/res), also for the nightly's "fast": the two apps sit side by side on a phone.
    sourceSets.getByName("fast").res.srcDir("src/debug/res")

    /**
     * Android Lint, as a GATE on new problems rather than a wall of old ones. The first run on this
     * codebase found 121 errors and 330 warnings (2026-12-20), all of them pre-existing: failing a
     * build on those teaches everyone to ignore the check. `lint-baseline.xml` records exactly that
     * set, so lint passes on what is already here and fails on anything NEW.
     *
     * To refresh the baseline after fixing a batch: delete the file and run `:app:lintPhoneDebug`
     * once (it writes a new one), then commit it. Never add to it to silence a problem you added.
     */
    // Every res/values-<language> is offered in Android 13's own per-app language setting.
    androidResources {
        generateLocaleConfig = true
    }

    lint {
        baseline = file("lint-baseline.xml")
        // A new text shows in English until somebody translates it (tools/i18n/strings.py missing <language>):
        // a pull request that adds one shouldn't need twenty languages. TranslationsTest checks what is there.
        disable += "MissingTranslation"
        // "Director" / "Directors": a label whose plural never shows its number, in English neither.
        // TranslationsTest holds every plural that does show it.
        disable += "ImpliedQuantity"
        abortOnError = true
        warningsAsErrors = false
        checkDependencies = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
        compose = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// Compose compiler reports (which composables skip, which parameters are unstable): only when asked,
// ./gradlew :app:assemblePhoneFast -PcomposeReports. Written to build/compose_compiler.
composeCompiler {
    if (project.hasProperty("composeReports")) {
        reportsDestination.set(layout.buildDirectory.dir("compose_compiler"))
        metricsDestination.set(layout.buildDirectory.dir("compose_compiler"))
    }
}

// Screen renders (Robolectric + Roborazzi): slow and memory-hungry, so they only run when asked:
// ./gradlew :app:testPhoneDebugUnitTest -Pscreens --tests '*screens*'. Pictures go to build/screens.
android.testOptions.unitTests.isIncludeAndroidResources = true
tasks.withType<Test>().configureEach {
    // Robolectric reaches into JDK internals that JDK 21+ closes by default: every run, since the
    // TV kit's Compose tests (TvLiftTest, TvThemeTypographyTest) read fonts outside the screens batch.
    jvmArgs(
        "--enable-native-access=ALL-UNNAMED",
        "--add-exports=java.base/jdk.internal.access=ALL-UNNAMED",
        "--add-opens=java.base/jdk.internal.access=ALL-UNNAMED",
        "--add-opens=java.base/java.io=ALL-UNNAMED",
        "--add-opens=java.base/java.lang=ALL-UNNAMED",
        "--add-opens=java.base/java.util=ALL-UNNAMED",
        "--add-opens=java.base/java.nio=ALL-UNNAMED",
        "--add-opens=java.base/sun.nio.ch=ALL-UNNAMED",
    )
    if (project.hasProperty("screens")) {
        maxHeapSize = "3g"
        // A fresh JVM per test class: late in the long batch, Robolectric's looper / Compose state
        // left by earlier classes froze first frames (TabsScreenTest, TilesScreenTest).
        forkEvery = 1
        systemProperty("roborazzi.test.record", "true")
        systemProperty("robolectric.graphicsMode", "NATIVE")
        // Every page in light mode: -Pscreens.light=true (screens.yml's "light").
        systemProperty("screens.light", (project.findProperty("screens.light") ?: "false").toString())
        // Every page in another language: -Pscreens.lang=ar (screens.yml's "lang").
        systemProperty("screens.lang", (project.findProperty("screens.lang") ?: "").toString())
        systemProperty("screens.out", "${layout.buildDirectory.get().asFile}/screens")
        systemProperty("screens.fixtures", System.getProperty("user.home") + "/lumora-design-refs/fixtures")
    } else {
        exclude("**/screens/**")
    }
}

dependencies {
    // TV app only: its Continue watching on the Google TV home screen (Watch Next).
    "tvImplementation"("androidx.tvprovider:tvprovider:1.1.0")
    // TV app only: the QR code of "Add a playlist from your phone" (R3-16). Apache-2.0.
    "tvImplementation"("com.google.zxing:core:3.5.4")
    // ── Compose, Material 3 Expressive (every phone screen) ──
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.foundation)
    implementation(libs.compose.animation)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    // A full M3 colour scheme from one seed: a title's colour becomes the page's theme. Apache-2.0.
    implementation(libs.material.kolor)
    implementation(libs.compose.material.icons.extended)
    debugImplementation(libs.compose.ui.tooling)
    // Installs the baseline profile (src/main/baseline-prof.txt: the app's start-up and scroll paths,
    // AOT-compiled) on sideloaded builds as well as Play installs (W5).
    implementation(libs.profileinstaller)
    // ── Stock AndroidX (W3: the Samsung libraries are gone) ──
    implementation(libs.core.ktx)
    implementation(libs.appcompat)
    implementation("androidx.customview:customview:1.2.0")
    implementation(libs.fragment.ktx)
    implementation(libs.recyclerview)
    // PreferenceManager.getDefaultSharedPreferences: the same packageName + "_preferences" file.
    implementation(libs.preference.ktx)

    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.lifecycle.viewmodel.ktx)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.exoplayer.dash)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.media3.ui)
    implementation(libs.media3.session)
    // The fold's posture (the player's tabletop deck when the phone is half-folded on a table).
    implementation(libs.window)
    // Video effects (brightness / contrast boost for dark files).
    implementation("androidx.media3:media3-effect:1.9.0")
    // FFmpeg audio decoders (DTS, DTS-HD core, TrueHD, AC3 / E-AC3, …) for files the device can't
    // decode itself: the video played but the audio was silent (Nuvio handles these). Prebuilt by
    // Jellyfin, versioned to match Media3.
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.9.0+1")
    // Styled subtitles (ASS / SSA) in their own look: libass (OwnLook.kt).
    implementation("io.github.peerless2012:ass-media:0.5.1")
    implementation("io.github.peerless2012:ass-kt:0.5.1")
    // Chromecast / Google TV: hand the stream to the TV, phone becomes the remote.
    implementation("com.google.android.gms:play-services-cast-framework:22.1.0")

    implementation(libs.okhttp)
    // Plugins (Nuvio-format scrapers): QuickJS, embedded, runs each scraper's JavaScript in its
    // own sandboxed runtime. quickjs-kt by dokar3, Apache-2.0 (QuickJS itself: MIT). 1.1.4 is the
    // first release whose Android libraries are 16 KB aligned (the alpha was 4 KB: a warning on
    // every launch on the Fold, as libtorrent4j's was).
    implementation("io.github.dokar3:quickjs-kt:1.1.4")
    implementation(libs.coil)
    implementation(libs.coil.network.okhttp)
    implementation(libs.coil.svg)
    implementation(libs.gson)
    implementation("androidx.documentfile:documentfile:1.1.0")
    // Torrent streaming for Stremio sources (libtorrent via libtorrent4j): phones + emulator ABIs.
    implementation("org.libtorrent4j:libtorrent4j:2.1.0-39")
    implementation("org.libtorrent4j:libtorrent4j-android-arm64:2.1.0-39")
    implementation("org.libtorrent4j:libtorrent4j-android-arm:2.1.0-39")
    implementation("org.libtorrent4j:libtorrent4j-android-x86_64:2.1.0-39")
    implementation("androidx.core:core-splashscreen:1.2.0")
    implementation(libs.paging.runtime)
    implementation(libs.paging.compose)
    implementation(libs.room.paging)
    implementation(libs.work.runtime)

    testImplementation(libs.junit)
    testImplementation("net.sf.kxml:kxml2:2.3.0") // XmlPullParser for XMLTV parser tests
    // A real SQLite on the JVM: the Room migration and the grid queries are tested against app/schemas.
    testImplementation("org.xerial:sqlite-jdbc:3.41.2.2")
    // Screens rendered on the server (src/test/.../screens): Robolectric with native graphics runs
    // the real activities and Roborazzi saves their pictures. Only with -Pscreens (see below).
    testImplementation("org.robolectric:robolectric:4.17")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.77.0")
    testImplementation("androidx.test:core-ktx:1.6.1")
    testImplementation("androidx.test.ext:junit-ktx:1.2.1")
    testImplementation("androidx.work:work-testing:2.12.0")
    // The downloader against a real local HTTP server (ranges, drops, redirects; W6-DLFIX).
    testImplementation(libs.okhttp.mockwebserver)
}

// A desktop JVM can't load the Android build of QuickJS: unit tests run the same library's JVM
// build, which carries the Linux / macOS / Windows engines (quickjs-kt's own instructions).
configurations.matching { it.name.endsWith("UnitTestRuntimeClasspath") }.configureEach {
    resolutionStrategy.dependencySubstitution {
        substitute(module("io.github.dokar3:quickjs-kt-android"))
            .using(module("io.github.dokar3:quickjs-kt-jvm:1.1.4"))
    }
}
