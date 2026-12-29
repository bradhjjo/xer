import java.util.Properties
import com.android.build.api.variant.HasUnitTestBuilder

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("androidx.baselineprofile")
}

// Hosts to offer on first launch, as "Label=address,Label=address". Kept out of git in
// local.properties (rex.defaultHosts=...) so the repo carries no tailnet names. A build can name its
// own with -Prex.defaultHosts=..., such as the demo build in docs/demo, pointed at a local demo server.
// Release and play builds are published, so they never take local.properties' hosts. A release build
// takes ones named with -P, for the startup benchmark and the baseline profile, and its version then
// ends in -hosts; a play build takes none.
val localProps = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
val namedHosts: String? = findProperty("rex.defaultHosts") as String?
val defaultHosts: String = namedHosts ?: localProps.getProperty("rex.defaultHosts", "")

// Where release builds find their updates: the GitHub releases of rex.updateRepo, a public repository.
val updateRepo: String = localProps.getProperty("rex.updateRepo", "bradhjjo/xer")

// Release signing comes from keystore.properties (also untracked); without it, release builds use
// the debug key so a sideloadable APK can still be produced. The play build is signed with the upload
// key, upload* in the same file, and Google Play signs what it serves with the release key, so a
// release APK installs over the app from Play and the other way round.
val keystoreProps = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

android {
    namespace = "com.jeffarese.rexmobile"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.bradhjjo.xer"
        minSdk = 26
        targetSdk = 36
        versionCode = 141
        versionName = "0.4.90"
        buildConfigField("String", "DEFAULT_HOSTS", "\"${defaultHosts.replace("\"", "")}\"")
        // Only release builds update themselves: others are signed with another key, so couldn't.
        buildConfigField("String", "UPDATE_REPO", "\"\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // The terminal engine, libghostty-vt, is built for 64-bit ARM only (scripts/build-libghostty.sh).
        ndk { abiFilters += "arm64-v8a" }
    }

    signingConfigs {
        if (keystoreProps.getProperty("storeFile") != null) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
        if (keystoreProps.getProperty("uploadStoreFile") != null) {
            create("upload") {
                storeFile = rootProject.file(keystoreProps.getProperty("uploadStoreFile"))
                storePassword = keystoreProps.getProperty("uploadStorePassword")
                keyAlias = keystoreProps.getProperty("uploadKeyAlias")
                keyPassword = keystoreProps.getProperty("uploadKeyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            buildConfigField("String", "DEFAULT_HOSTS", "\"${namedHosts.orEmpty().replace("\"", "")}\"")
            // scripts/publish-release.sh refuses a version with a suffix.
            if (namedHosts != null) versionNameSuffix = "-hosts"
            if (signingConfigs.findByName("release") != null) {
                buildConfigField("String", "UPDATE_REPO", "\"$updateRepo\"")
            }
        }
        // For Google Play, as an app bundle (bundlePlay): a release that leaves updating to Play, as Play
        // requires, so it has no updater and can't install apps (src/play/AndroidManifest.xml).
        create("play") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.findByName("upload") ?: signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            buildConfigField("String", "DEFAULT_HOSTS", "\"\"")
            versionNameSuffix = null
            buildConfigField("String", "UPDATE_REPO", "\"\"")
            matchingFallbacks += "release"
        }
        // For the instrumented engine benchmarks: like debug, but not debuggable, so ART compiles the
        // engine as it does in a release. See docs/perf/README.md.
        create("benchmark") {
            initWith(getByName("debug"))
            isDebuggable = false
            // The release key where there is one, so it installs over a release build.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }
    testBuildType = "benchmark"

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    // Fonts stored as they are load straight from the APK, where deflated ones are inflated into memory first.
    // Jetendard is named .otf to be deflated, to half its size: only those who choose it load it.
    androidResources { noCompress += "ttf" }
    testOptions {
        // The emulator core touches android.util/graphics only for logging and color parsing.
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
        unitTests.all { test ->
            // A Compose test that never goes idle makes every later one in its process time out
            // (AppNotIdleException), so each class gets its own, a few at a time.
            test.setForkEvery(1)
            test.maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)
            // The terminal engine built for this machine, a Mac or x86_64 Linux (scripts/build-libghostty.sh).
            test.systemProperty("java.library.path", rootProject.file("terminal/native/host").path)
            listOf("REX_LIVE_HOST", "REX_LIVE_READONLY_HOST").forEach { name ->
                System.getenv(name)?.let { test.environment(name, it) }
            }
        }
    }
}

// The benchmark build type is for instrumented benchmarks only, and play differs from release only in
// what it leaves out: no unit test run of their own.
androidComponents {
    beforeVariants(selector().withBuildType("benchmark")) { (it as HasUnitTestBuilder).enableUnitTest = false }
    beforeVariants(selector().withBuildType("play")) { (it as HasUnitTestBuilder).enableUnitTest = false }
}

// The app's baseline profile, from the generator in :baselineprofile (scripts/generate-baseline-profile.sh).
// It is checked in, in src/main/generated/baselineProfiles, so a build needs neither the generator nor a
// device, and it goes in every build type: the benchmark builds that measure it too.
baselineProfile {
    automaticGenerationDuringBuild = false
    mergeIntoMain = true
}

// The fonts', the terminal engine's and the tab logos' licenses ship inside the app, for Settings' open-source licenses page.
val licenseAssets = layout.buildDirectory.dir("generated/licenseAssets")
val copyLicenses = tasks.register<Copy>("copyLicenses") {
    from("FONT-LICENSE-OFL.txt")
    from("D2CODING-OFL.txt")
    from("JETENDARD-OFL.txt")
    from("PRETENDARD-OFL.txt")
    from(rootProject.file("terminal/native/ENGINE-LICENSES.txt"))
    from(rootProject.file("art/glyphs/GLYPH-LICENSES.txt"))
    into(licenseAssets.map { it.dir("licenses") })
}
android.sourceSets.getByName("main").assets.directories += licenseAssets.get().asFile.path
tasks.named("preBuild") { dependsOn(copyLicenses) }

dependencies {
    implementation(project(":terminal"))

    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-process:2.8.7")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // A fallback when the phone's DNS can't find GitHub or the voice model host, as over Tailscale on mobile data.
    implementation("com.squareup.okhttp3:okhttp-dnsoverhttps:4.12.0")
    // Its Java classes only: src/main/jniLibs has a smaller native library, from scripts/build-onnxruntime.sh,
    // to build again when this version changes.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.24.3")
    // Scans a pairing code without the camera permission: Play services draws the scanner.
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // 1.3, which Compose brings, installs no profile on Android 15 or later; 1.4 does. The updater also
    // uses its writer to make the profile it installs with an update (Updater.dexMetadata).
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    baselineProfile(project(":baselineprofile"))

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    androidTestImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
