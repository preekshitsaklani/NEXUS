plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.ksp)
    alias(libs.plugins.kotlin.compose)
    id("com.chaquo.python")
}

android {
    namespace = "com.nexus.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.nexus.app"
        minSdk = 33
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    testOptions {
        // android.util.Log etc. return defaults instead of throwing in JVM tests
        unitTests.isReturnDefaultValues = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        // llama-android.aar was compiled with Kotlin 2.3; skip the metadata version check
        // so our Kotlin 2.0 compiler can still read its types without a hard failure
        freeCompilerArgs += "-Xskip-metadata-version-check"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

chaquopy {
    defaultConfig {
        // system python3 is 3.14 which chaquopy 16 can't use for .pyc
        // disabling bytecode compilation so build doesn't warn every time
        pyc {
            src = false
            pip = false
        }
        pip {
            install("youtube-transcript-api")
            install("requests")
            install("beautifulsoup4")
            // howlongtobeatpy excluded: requires fake_useragent~=2.2 unavailable in Chaquopy pip
        }
    }
}

dependencies {
    // Core Android
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)

    // Compose
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)

    // Navigation
    implementation(libs.androidx.navigation.compose)

    // Room database
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // WorkManager
    implementation(libs.androidx.work.runtime)

    // JSON serialization (works without the plugin for basic use)
    implementation(libs.kotlinx.serialization.json)

    // Coroutines
    implementation(libs.kotlinx.coroutines.android)

    // DataStore
    implementation(libs.androidx.datastore)

    // Networking
    implementation(libs.ktor.client.android)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.json)

    // Image loading
    implementation(libs.coil.compose)

    // Testing
    testImplementation(libs.junit)
    // Real org.json for JVM unit tests (android.jar ships stubs that throw)
    testImplementation("org.json:json:20240303")
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    // On-Device LLM (LlaMa.cpp)
    implementation(files("libs/llama-android.aar"))

    // ONNX Runtime — Whisper ASR + Kokoro TTS inference (Engine B)
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.20.0")

    // DocumentFile — resolve ACTION_OPEN_DOCUMENT_TREE content:// URIs
    implementation("androidx.documentfile:documentfile:1.0.1")

    // OkHttp — Orbot/SOCKS5 proxy routing in SecureBrowser
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // WebKit — ProxyController for process-wide SOCKS5 proxy override in SecureBrowser
    implementation("androidx.webkit:webkit:1.12.1")

    // ProcessLifecycleOwner — app foreground/background detection for model lifecycle
    implementation("androidx.lifecycle:lifecycle-process:2.8.7")
}