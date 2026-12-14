// Android and the desktop shared module compile src/commonMain directly. The browser imports
// this small ES module, which contains the same rules without either native playback engine.
plugins {
    kotlin("multiplatform") version "2.4.21"
}

kotlin {
    js {
        useEsModules()
        browser()
        binaries.library()
        // Vite is the bundler. Use the browser project's TypeScript for validation.
        compilerOptions {
            freeCompilerArgs.add("-Xgenerate-dts")
            sourceMap.set(false)
        }
    }
}

tasks.register<Sync>("webModule") {
    from(tasks.named("compileProductionLibraryKotlinJs")) {
        include("*.mjs", "*.d.mts")
        filteringCharset = "UTF-8"
        // Some linker versions still emit maps. Keep only the modules and declarations,
        // dropping relative map references that would point outside the relocated bundle.
        filter { line -> line.takeUnless { it.startsWith("//# sourceMappingURL=") } }
    }
    into("../browser/src/generated")
    doLast {
        check(destinationDir.resolve("player.mjs").isFile && destinationDir.resolve("player.d.mts").isFile)
    }
}
