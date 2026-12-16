// AGP 9 compiles Kotlin itself ("built-in Kotlin"), so the kotlin-android plugin is NOT applied.
// It still uses whatever Kotlin Gradle plugin is on the build classpath; LiteRT-LM 0.20.1 is
// built with Kotlin 2.4, so we pin a newer compiler here instead of AGP's older default.
buildscript {
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.5.0")
    }
}

plugins {
    id("com.android.application") version "9.5.3" apply false
}
