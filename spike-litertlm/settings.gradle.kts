// N-00 spike: a throwaway, self-contained Gradle build. Nothing here is reused by NEXUS itself;
// only SPIKE_REPORT.md and the CSV results are kept.
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "spike-litertlm"
include(":app")
