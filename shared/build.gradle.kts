// ChiliFin shared logic (plan step 3.2): Jellyfin access, sign-in, browsing, playback info,
// progress reporting. Kotlin Multiplatform with a JVM target (PC application) and an Android
// target (for the Android app after the Wholphin 1.2.0 merge, see docs/plan.md).
// Built from the desktop build (desktop/settings.gradle.kts), not from the Android build in the
// repository root.

plugins {
    kotlin("multiplatform")
    kotlin("plugin.serialization")
    id("com.android.kotlin.multiplatform.library")
}

apply(from = "../gradle/chilifin-revision.gradle.kts")

group = "app.chilifin"
version = "0.2.0"

val jellyfinSdk = "1.7.1"
val coroutines = "1.10.2"
val serialization = "1.12.0"

kotlin {
    jvmToolchain(21)
    jvm()
    android {
        namespace = "app.chilifin.shared"
        compileSdk = 37
        minSdk = 23
    }

    sourceSets {
        commonMain { kotlin.srcDir("../player-core/src/commonMain/kotlin") }
        commonMain.dependencies {
            api("org.jellyfin.sdk:jellyfin-core:$jellyfinSdk")
            api("org.jetbrains.kotlinx:kotlinx-coroutines-core:$coroutines")
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:$serialization")
        }
        jvmMain { resources.srcDir(tasks.named("writeChiliFinRevision")) }
        jvmTest {
            kotlin.srcDir("../player-core/src/jvmTest/kotlin")
            resources.srcDir("../player-core/src/jvmTest/resources")
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:$coroutines")
        }
    }
}
