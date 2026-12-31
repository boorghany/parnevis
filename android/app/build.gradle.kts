import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Every build gets the next build number (see build.sh), shown in the app as "0.1.0 (build N)".
val buildNumber = (findProperty("buildNumber") as String?)?.toInt() ?: 1

// Release (Cafe Bazaar) signing key: signing/keystore.properties + signing/release.jks, git-ignored.
// Losing it means Bazaar won't accept updates, so it must be backed up outside this folder.
val releaseKey = rootProject.file("signing/keystore.properties").takeIf { it.exists() }?.let { f ->
    Properties().apply { f.inputStream().use { load(it) } }
}

android {
    namespace = "local.voice2text.persiandictation"
    compileSdk = 35

    defaultConfig {
        // Published on Cafe Bazaar under this id (0.18.0+); the code's package stays local.voice2text.
        applicationId = "ir.boorghany.persiandictation.offline"
        minSdk = 28 // InputMethodService.switchToPreviousInputMethod()
        targetSdk = 35
        versionCode = buildNumber
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        versionName = "1.0.0-offline"
    }

    signingConfigs {
        if (releaseKey != null) create("release") {
            storeFile = rootProject.file(releaseKey.getProperty("storeFile"))
            storePassword = releaseKey.getProperty("storePassword")
            keyAlias = releaseKey.getProperty("keyAlias")
            keyPassword = releaseKey.getProperty("keyPassword")
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // The model is already int4: storing it uncompressed lets Android read it without inflating 40 MB.
    androidResources { noCompress += listOf("tzf", "onnx") }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation(project(":core"))
}
