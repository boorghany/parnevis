import com.android.build.api.variant.ApplicationVariant
import java.util.Properties

plugins {
    id("com.android.application")
    kotlin("plugin.serialization") version "2.4.0"
    kotlin("plugin.compose") version "2.4.0"
}

// Persian Dictation: release key (Cafe Bazaar), git-ignored in android/signing/; see CLAUDE.md.
val releaseKey = rootProject.file("../signing/keystore.properties").takeIf { it.exists() }?.let { f ->
    Properties().apply { f.inputStream().use { load(it) } }
}

android {
    compileSdk = 37
    buildToolsVersion = "37.0.0" // Persian Dictation: the build-tools installed here

    defaultConfig {
        // Parnevis's Cafe Bazaar id: since 2.1.0 the full keyboard is the published app (it replaces the voice-only one).
        applicationId = "ir.boorghany.persiandictation"
        minSdk = 21
        targetSdk = 37
        versionCode = (findProperty("buildNumber") as String?)?.toInt() ?: 30
        versionName = "2.1.4"
        ndk {
            abiFilters.clear()
            abiFilters.addAll(listOf("arm64-v8a")) // the phones and emulator we test on
        }
        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        // Parnevis: provider authorities from our own id (were HeliBoard's fixed helium314.keyboard.*, which made the
        // install fail next to HeliBoard or another build of this keyboard: INSTALL_FAILED_CONFLICTING_PROVIDER).
        resValue("string", "clipboard_provider_authority", "ir.boorghany.persiandictation.clipprovider")
        resValue("string", "gesture_data_provider_authority", "ir.boorghany.persiandictation.provider")
        // Parnevis: the feedback form's endpoint. Builds always use the production URL; only an emulator test build
        // passes -PfeedbackTestUrl=http://<host>:<port>/v1/feedback (a local collector), which also allows cleartext.
        val feedbackTestUrl = findProperty("feedbackTestUrl") as String?
        buildConfigField("String", "FEEDBACK_URL",
            "\"${feedbackTestUrl ?: "https://parnevis.boorghany.ir/feedback/v1/feedback"}\"")
        manifestPlaceholders["usesCleartextTraffic"] = (feedbackTestUrl?.startsWith("http://") == true).toString()
    }

    signingConfigs {
        if (releaseKey != null) create("bazaar") {
            storeFile = rootProject.file("../signing/" + releaseKey.getProperty("storeFile").substringAfterLast('/'))
            storePassword = releaseKey.getProperty("storePassword")
            keyAlias = releaseKey.getProperty("keyAlias")
            keyPassword = releaseKey.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("bazaar")
            isMinifyEnabled = true
            isShrinkResources = false
            isDebuggable = false
            isJniDebuggable = false
        }
        create("nouserlib") { // same as release, but does not allow the user to provide a library
            isMinifyEnabled = true
            isShrinkResources = false
            isDebuggable = false
            isJniDebuggable = false
        }
        debug {
            resValue("string", "clipboard_provider_authority", "ir.boorghany.persiandictation.debug.clipprovider")
            resValue("string", "gesture_data_provider_authority", "ir.boorghany.persiandictation.debug.provider")
            // "normal" debug has minify for smaller APK to fit the GitHub 25 MB limit when zipped
            // and for better performance in case users want to install a debug APK
            isMinifyEnabled = true
            isJniDebuggable = false
            applicationIdSuffix = ".debug"
        }
        create("runTests") { // build variant for running tests on CI that skips tests known to fail
            isMinifyEnabled = false
            isJniDebuggable = false
        }
        create("debugNoMinify") { // for faster builds in IDE
            resValue("string", "clipboard_provider_authority", "ir.boorghany.persiandictation.debug.clipprovider")
            resValue("string", "gesture_data_provider_authority", "ir.boorghany.persiandictation.debug.provider")
            isDebuggable = true
            isMinifyEnabled = false
            isJniDebuggable = false
            signingConfig = signingConfigs.getByName("debug")
            applicationIdSuffix = ".debug"
            isDefault = true
        }

        androidComponents.onVariants { variant: ApplicationVariant ->
            if (variant.buildType == "debug") {
                // got a little too big for GitHub after some dependency upgrades, so we remove the largest dictionary
                variant.androidResources.ignoreAssetsPatterns = listOf("main_ro.dict")
                variant.proguardFiles = emptyList()
                //noinspection ProguardAndroidTxtUsage we intentionally use the "normal" file here
                variant.proguardFiles.add(project.layout.buildDirectory.file(project.buildFile.parent + "/dontoptimize.pro"))
                variant.proguardFiles.add(project.layout.buildDirectory.file(project.buildFile.parent + "/proguard-rules.pro"))
            }
            variant.outputs.forEach { output ->
                if (output is com.android.build.api.variant.impl.VariantOutputImpl) {
                    output.outputFileName = "Parnevis-${defaultConfig.versionName}-build${defaultConfig.versionCode}-${variant.buildType}.apk"
                }
            }
        }
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
        resValues = true // Parnevis: provider authorities (defaultConfig)
        compose = true
    }

    externalNativeBuild {
        ndkBuild {
            path = File("src/main/jni/Android.mk")
        }
    }
    ndkVersion = "28.0.13004108"

    packaging {
        jniLibs {
            // shrinks APK by 3 MB, zipped size unchanged
            useLegacyPackaging = true
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // see https://github.com/HeliBorg/HeliBoard/issues/477
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    namespace = "helium314.keyboard.latin"

    // Parnevis: tinyasr (on-device recognition) from android/ondevice, built by android/offline/build-native.sh.
    // The model is already int4: stored uncompressed, so Android reads it without inflating 40 MB.
    sourceSets.getByName("main") {
        kotlin.srcDir("../../ondevice/src/main/kotlin")
        jniLibs.srcDir("../../ondevice/src/main/jniLibs")
        assets.srcDir("../../ondevice/src/main/assets")
    }
    androidResources { noCompress += listOf("tzf", "onnx") }
    lint {
        abortOnError = true
    }
}

dependencies {
    implementation(project(":core")) // SpokenPunctuation / Corrections (the Google engine in it is no longer used here)
    // androidx
    implementation("androidx.core:core-ktx:1.17.0") // 1.18.0 requires minSdk 23
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    implementation("androidx.autofill:autofill:1.3.0")
    implementation("androidx.viewpager2:viewpager2:1.1.0")

    // kotlin
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")

    // compose
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation(platform("androidx.compose:compose-bom:2025.11.01")) // newer requires minSdk 23
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    "debugNoMinifyImplementation"("androidx.compose.ui:ui-tooling")
    implementation("androidx.navigation:navigation-compose:2.9.8")
    implementation("sh.calvin.reorderable:reorderable:3.1.0") // for easier re-ordering
    implementation("com.github.skydoves:colorpicker-compose:1.1.3") // for user-defined colors, newer requires minSdk 23

    // test
    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit")
    testImplementation("org.mockito:mockito-core:5.23.0")
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("androidx.test:runner:1.7.0")
    testImplementation("androidx.test:core:1.7.0")
}
