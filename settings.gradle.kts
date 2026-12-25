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
        // Only for com.github.nextcloud:Android-SingleSignOn (Files-app SSO),
        // which isn't published to Maven Central.
        maven("https://jitpack.io") {
            content { includeGroup("com.github.nextcloud") }
        }
    }
}

rootProject.name = "NextcloudAssistant"
include(":app")
// Generates app/src/release/generated/baselineProfiles and benchmarks the startup.
include(":baselineprofile")
