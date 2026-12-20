plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("androidx.baselineprofile")
    id("kotlin-parcelize")
}

android {
    namespace = "app.ios.messages"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.ios.messages"
        minSdk = 31
        targetSdk = 36
        versionCode = 25
        versionName = "3.5"
        // SHA-256 of the release signing certificate. At start-up the app compares it with the
        // certificate it is actually signed with; a re-signed / re-packaged copy locks itself.
        // If you ever change release.jks, update this value (keytool -list -v -keystore release.jks).
        buildConfigField("String", "CERT_SHA256", "\"C16DDD8ADAFDEC27F547A8126F22183F2E1D1E3E76439DCABCB2A71B96EF938A\"")
        buildConfigField("boolean", "BENCH", "false")
    }

    signingConfigs {
        create("release") {
            storeFile = file("release.jks")
            // Prefer environment variables so the passwords need not live in a public repository.
            storePassword = System.getenv("IMSG_STORE_PASSWORD") ?: "iosmessages"
            keyAlias = "ios"
            keyPassword = System.getenv("IMSG_KEY_PASSWORD") ?: "iosmessages"
        }
    }
    buildTypes {
        release {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            signingConfig = signingConfigs.getByName("release")
        }
        // Built only for :benchmark (Macrobenchmark). Same code as release, signed with the release key,
        // plus a flag that lets the benchmark seed a synthetic list.
        create("benchmark") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("release")
            matchingFallbacks += listOf("release")
            isDebuggable = false
            buildConfigField("boolean", "BENCH", "true")
        }
    }
    // The baseline-profile variants (nonMinifiedRelease / benchmarkRelease) are created by the plugin. Only for the one that
    // records the profile: seed a synthetic list so an empty emulator has rows to scroll. Never in a shipped build.
    buildTypes.configureEach {
        if (name == "nonMinifiedRelease") buildConfigField("boolean", "BENCH", "true")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

// Kotlin 2.0 Compose compiler plugin: strong skipping is on by default (fewer needless recompositions).
composeCompiler {
    stabilityConfigurationFile.set(rootProject.layout.projectDirectory.file("app/compose_compiler_config.conf"))
}

baselineProfile {
    // Off for now: it reorders the release dex, and the hand-written baseline-prof.txt marks everything as startup.
    // Turn it on again once a generated profile is committed and the release build has been tested.
    dexLayoutOptimization = false
    // The profile is generated on demand (CI workflow "Baseline profile") and committed; a normal release build only merges it.
    automaticGenerationDuringBuild = false
    saveInSrc = true
}

dependencies {
    baselineProfile(project(":baselineprofile"))
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2025.02.00"))
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    // lifecycleScope (used to run the integrity re-check off the main thread). Already in the graph; made explicit.
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    // Debug builds only (github.com/square/leakcanary): finds leaked activities / popups. Not shipped in release.
    debugImplementation("com.squareup.leakcanary:leakcanary-android:2.14")
}
