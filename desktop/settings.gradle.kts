// Separate Gradle build for the PC prototype (plan step 3.1). It is deliberately not included in
// the Android build in the repository root, so `:app` is not affected by anything in here.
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

rootProject.name = "chillfin-desktop"
