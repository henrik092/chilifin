// Separate Gradle build for the PC application (plan phase 3). It is deliberately not included
// in the Android build in the repository root, so `:app` is not affected by anything in here.
// The shared Kotlin Multiplatform module lives in ../shared and is built from here.
pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        google()
    }
}

rootProject.name = "chilifin-desktop"

include(":shared")
project(":shared").projectDir = file("../shared")
