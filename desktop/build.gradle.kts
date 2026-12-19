// ChiliFin for the PC (plan phase 3): Compose Desktop UI, mpv player, Jellyfin logic from ../shared.
// Build and run instructions: docs/development.md -> "PC application".
import org.gradle.api.attributes.Attribute

plugins {
    kotlin("jvm") version "2.4.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21"
    id("org.jetbrains.compose") version "1.13.0"
    kotlin("plugin.serialization") version "2.4.21" apply false
    // The three below are only for ../shared; declared here so all plugins share one class loader.
    kotlin("multiplatform") version "2.4.21" apply false
    id("com.android.kotlin.multiplatform.library") version "9.5.0" apply false
}

apply(from = "../gradle/chilifin-revision.gradle.kts")

group = "app.chilifin"
version = file("../gradle/chilifin-version.txt").readText().trim()

val buildNumber = providers.exec {
    commandLine("git", "rev-list", "--count", "HEAD")
}.standardOutput.asText.get().trim()

// Both launchers put this JAR first, even if an old versioned JAR remains after unpacking.
tasks.jar {
    archiveFileName.set("chilifin-desktop.jar")
}

tasks.processResources {
    from("../i18n") { into("i18n"); include("*.json") }
    from(tasks.named("writeChiliFinRevision"))
    val metadata = mapOf("version" to project.version.toString(), "buildNumber" to buildNumber)
    inputs.properties(metadata)
    filesMatching("chilifin-version.properties") { expand(metadata) }
}

kotlin {
    jvmToolchain(21)
}

val composeVersion = "1.13.0"
val lwjglVersion = "3.4.3"
val currentOs = if (System.getProperty("os.name").lowercase().contains("windows")) "windows" else "linux"

// Native parts that differ per operating system. `stage` uses the current OS, `windowsZip`
// collects the Windows ones, so the Windows build can be produced on Linux.
val windowsNatives: Configuration = configurations.create("windowsNatives")

// CI can run the two source checks without compiling either application.
// The same files still belong to the regular test suite.
val repositoryRules by sourceSets.creating {
    kotlin.srcDir("src/test/kotlin")
    kotlin.include("**/DocsMarkdownTest.kt", "**/CancellationRuleTest.kt")
}

dependencies {
    implementation("org.jetbrains.compose.desktop:desktop:$composeVersion")
    implementation(project(":shared"))
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.12.0")
    implementation("org.jetbrains.compose.material3:material3:1.9.0")
    implementation("io.coil-kt.coil3:coil-compose:3.6.3")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.6.3")
    implementation("net.java.dev.jna:jna:5.19.1")
    listOf("lwjgl", "lwjgl-glfw", "lwjgl-opengl").forEach {
        implementation("org.lwjgl:$it:$lwjglVersion")
        runtimeOnly("org.lwjgl:$it:$lwjglVersion:natives-$currentOs")
        windowsNatives("org.lwjgl:$it:$lwjglVersion:natives-windows")
    }
    runtimeOnly("org.jetbrains.compose.desktop:desktop-jvm-$currentOs-x64:$composeVersion")
    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    add(repositoryRules.implementationConfigurationName, kotlin("test-junit"))
    // The Compose compiler plugin checks for its runtime even for plain Kotlin sources.
    add(repositoryRules.compileOnlyConfigurationName, "org.jetbrains.compose.runtime:runtime:$composeVersion")
    windowsNatives("org.jetbrains.compose.desktop:desktop-jvm-windows-x64:$composeVersion")
}

compose.desktop {
    application {
        mainClass = "app.chilifin.desktop.MainKt"
    }
}

// Jars from Maven can share a file name (e.g. runtime-saveable-desktop from JetBrains and from
// androidx), so every library jar gets its group as prefix. The Gradle cache path is
// <group>/<name>/<version>/<hash>/<file>.
fun CopySpec.libraries(classpath: Any) = from(classpath) {
    into("lib")
    eachFile {
        // The shared project is built locally. Its fourth parent is the checkout name.
        val group = if (file.parentFile.name == "libs" && file.parentFile.parentFile.name == "build") {
            "app.chilifin"
        } else {
            file.parentFile.parentFile.parentFile.parentFile.name
        }
        name = "$group-$name"
    }
}

// Plain folder with all jars for the current OS (build/stage/lib) plus the start script. This way
// the prototype runs without Gradle and without holding the build lock of the box.
tasks.register<Sync>("stage") {
    group = "distribution"
    description = "Copies the PC app and its runtime libraries for the current OS to build/stage."
    into(layout.buildDirectory.dir("stage"))
    from(tasks.jar) { into("lib") }
    libraries(configurations.runtimeClasspath)
    from("dist/linux") { filePermissions { unix("rwxr-xr-x") } }
}

// Resolvable classpath with the Windows natives instead of the ones of the current OS.
val windowsRuntimeClasspath: Configuration = configurations.create("windowsRuntimeClasspath") {
    isCanBeConsumed = false
    isCanBeResolved = true
    extendsFrom(configurations.implementation.get(), windowsNatives)
    val source = configurations.runtimeClasspath.get().attributes
    attributes {
        source.keySet().forEach { key ->
            @Suppress("UNCHECKED_CAST")
            attribute(key as Attribute<Any>, source.getAttribute(key)!!)
        }
    }
}

// Zip for Windows x64: jars, start script and instructions. Needs a Java 21 runtime and
// libmpv-2.dll on the target PC (see dist/windows/README.txt).
tasks.register<Zip>("windowsZip") {
    group = "distribution"
    description = "Builds a runnable Windows x64 zip of the PC app (without Java and libmpv)."
    archiveFileName.set("chilifin-desktop-windows-x64.zip")
    destinationDirectory.set(layout.buildDirectory.dir("distributions"))
    into("chilifin-desktop") {
        from(tasks.jar) { into("lib") }
        libraries(windowsRuntimeClasspath)
        from("dist/windows")
    }
}

// Both suites must run in a fresh checkout, even if compilation was cached.
allprojects {
    tasks.withType<Test>().configureEach {
        outputs.doNotCacheIf("Run tests in each checkout") { true }
    }
}

tasks.register<Test>("testRepositoryRules") {
    group = "verification"
    description = "Checks documentation and coroutine cancellation without building the PC app."
    testClassesDirs = repositoryRules.output.classesDirs
    classpath = repositoryRules.runtimeClasspath
    outputs.upToDateWhen { false } // Both rules read the working tree.
}

// DocsMarkdownTest and CancellationRuleTest inspect the working tree, including
// comments and files outside the compiled classpath.
tasks.test {
    outputs.upToDateWhen { false }
    inputs.files(fileTree("..") { include("*.md", "docs/**") }).withPropertyName("docs")
    inputs.files(fileTree("../app/src/main")).withPropertyName("appSources")
}
