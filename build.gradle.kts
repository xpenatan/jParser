plugins {
    base
}

group = "com.github.xpenatan.jParser"

val checkoutSnapshot = providers.exec {
    workingDir(rootDir)
    commandLine("git", "rev-parse", "HEAD")
}.standardOutput.asText.map { "${it.trim().take(7)}-SNAPSHOT" }

version = providers.gradleProperty("jParserSnapshot").orElse(checkoutSnapshot).get()

tasks.register("snapshotVersion") {
    group = "help"
    description = "Prints the snapshot version for this checkout."
    val snapshot = project.version.toString()
    doLast {
        logger.quiet(snapshot)
    }
}
