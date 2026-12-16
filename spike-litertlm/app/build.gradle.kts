plugins {
    id("com.android.application")
}

android {
    namespace = "dev.nexus.spike"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.nexus.spike"
        minSdk = 31 // Android 12, the NEXUS floor. LiteRT-LM itself needs 24 (see its AAR manifest).
        targetSdk = 36
        versionCode = 1
        versionName = "0.0.1-spike"
        ndk { abiFilters += "arm64-v8a" } // The AAR also ships x86_64 for emulators; phones are arm64.
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    // Pinned, not "latest.release": a benchmark must name the exact runtime it measured.
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.20.1")
    // Already a transitive dependency of LiteRT-LM (1.11.0); declared so the version is visible.
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
}
