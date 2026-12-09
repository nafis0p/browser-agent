plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "app.browseragent"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.browseragent"
        minSdk = 26
        targetSdk = 34
        versionCode = 6
        versionName = "0.5.0-gecko"

        // GeckoView's omni AAR bundles every ABI; keep the two ARM ones
        // (32-bit phones need armeabi-v7a, modern phones use arm64-v8a).
        ndk {
            abiFilters.add("armeabi-v7a")
            abiFilters.add("arm64-v8a")
        }
    }

    // One fixed debug key (made by the build workflow from debug.keystore.b64). Every build is
    // signed alike, so a new APK installs over the old one and keeps the app's data. When the
    // file is missing (a local build) the normal debug key is used.
    val fixedKey = file("debug.keystore")
    if (fixedKey.exists()) {
        signingConfigs.getByName("debug") {
            storeFile = fixedKey
            storeType = "pkcs12"
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
        // GeckoView drags in AndroidX / Kotlin libs built with a newer Kotlin than our
        // compiler. Let the compiler read their (compatible) metadata anyway.
        freeCompilerArgs += listOf("-Xskip-metadata-version-check")
    }
    buildFeatures {
        compose = true
    }
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

// GeckoView's transitive AndroidX libraries declare a newer compileSdk / AGP than this
// project uses. They are runtime-only dependencies here, so skip the AAR metadata check.
tasks.configureEach {
    if (name.endsWith("AarMetadata")) {
        enabled = false
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.5")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")

    // Draws the SVG icons (app/src/main/assets/icons/NAME.svg).
    implementation("com.caverock:androidsvg-aar:1.4")

    // Firefox engine. Dynamic version = latest release; pin it once a build works.
    implementation("org.mozilla.geckoview:geckoview-omni:+")
}
