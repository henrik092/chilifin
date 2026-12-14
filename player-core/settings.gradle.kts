// The browser needs only the portable player rules, independent of the Android SDK and Jellyfin.
pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement { repositories { mavenCentral() } }
rootProject.name = "player"
