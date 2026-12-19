import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Upload key for Google Play: create android/keystore.properties (never commit it) with
// storeFile=..., storePassword=..., keyAlias=..., keyPassword=... It signs the play build only.
val keystoreProps = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

// One place for the version: versionCode is derived (1.2.3 -> 10203), so every release only bumps this.
val appVersion = "1.1.9"

android {
    namespace = "com.monitool.app"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.monitool.app"
        minSdk = 26
        targetSdk = 36
        versionCode = appVersion.split(".").map(String::toInt).let { (a, b, c) -> a * 10000 + b * 100 + c }
        versionName = appVersion
    }

    signingConfigs {
        if (keystoreProps.isNotEmpty()) create("release") {
            storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
            storePassword = keystoreProps.getProperty("storePassword")
            keyAlias = keystoreProps.getProperty("keyAlias")
            keyPassword = keystoreProps.getProperty("keyPassword")
        }
    }

    // github: the APK on GitHub Releases, updates itself from there (needs REQUEST_INSTALL_PACKAGES).
    // play: the Google Play build, updated by Play only (Play forbids self-updating and that permission).
    flavorDimensions += "store"
    productFlavors {
        // PAYWALL: Pro features need the "pro" purchase; only the play build can sell it, so the GitHub build stays free.
        create("github") {
            dimension = "store"
            buildConfigField("boolean", "SELF_UPDATE", "true")
            buildConfigField("boolean", "PAYWALL", "false")
            // always this PC's debug key: the same key as every APK published so far, so phones keep updating
            signingConfig = signingConfigs.getByName("debug")
        }
        create("play") {
            dimension = "store"
            buildConfigField("boolean", "SELF_UPDATE", "false")
            buildConfigField("boolean", "PAYWALL", "true")
            // the upload key from keystore.properties; Play re-signs with its own app signing key
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    buildTypes {
        release {
            // signing comes from the flavor (above): github = debug key, play = upload key
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.19.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Google Play Billing for the Pro purchase: the play build only
    "playImplementation"("com.android.billingclient:billing:9.2.1")
}
