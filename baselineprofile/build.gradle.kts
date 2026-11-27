plugins {
    id("com.android.test")
    id("androidx.baselineprofile")
}

// Generates the app's baseline profile: what ART compiles ahead of time from the moment an update is
// installed (see docs/perf/startup.md). scripts/generate-baseline-profile.sh runs it against the demo
// server of docs/demo, on the emulator.
android {
    namespace = "com.jeffarese.rexmobile.baselineprofile"
    compileSdk = 36

    defaultConfig {
        minSdk = 28
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    targetProjectPath = ":app"

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// The emulator the script names in ANDROID_SERIAL, rather than a Gradle-managed one: it has to reach
// the demo server on the Mac.
baselineProfile {
    useConnectedDevices = true
}

dependencies {
    implementation("androidx.test.ext:junit:1.2.1")
    implementation("androidx.test.uiautomator:uiautomator:2.3.0")
    implementation("androidx.benchmark:benchmark-macro-junit4:1.3.4")
}
