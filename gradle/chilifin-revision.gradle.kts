// Both builds use the same marker. Keep it separate from the desktop version file
// because installed updaters expect exactly two lines there.
val head = providers.exec {
    commandLine("git", "rev-parse", "HEAD")
}.standardOutput.asText
val changes = providers.exec {
    commandLine("git", "status", "--porcelain", "--untracked-files=normal")
}.standardOutput.asText
val revision = changes.zip(head) { status, sha -> if (status.isBlank()) sha.trim() else "local" }

abstract class WriteChiliFinRevision : DefaultTask() {
    @get:Input abstract val commit: Property<String>
    @get:OutputDirectory abstract val directory: DirectoryProperty

    @TaskAction fun write() {
        directory.file("chilifin-commit.txt").get().asFile.writeText(commit.get())
    }
}

tasks.register<WriteChiliFinRevision>("writeChiliFinRevision") {
    commit.set(revision)
    directory.set(layout.buildDirectory.dir("generated/chilifinRevision"))
}
