plugins { `java-library` }

tasks.compileJava { options.release.set(22) }

val builder = parent!!.parent!!.project("builder")
val arch = when (val cpu = System.getProperty("os.arch").lowercase()) {
    "amd64" -> "x86_64"
    "arm64" -> "aarch64"
    else -> cpu
}
val desktop = when (System.getProperty("os.name").substringBefore(' ')) {
    "Windows" -> "windows-$arch" to "bin/testlib.dll"
    "Mac" -> "macos-$arch" to "lib/libtestlib.dylib"
    "Linux" -> "linux-$arch" to "lib/libtestlib.so"
    else -> error("Unsupported desktop host")
}
val host = desktop.first
val binary = desktop.second

val selected = providers.gradleProperty("ffmVariant").getOrElse("release")
val variants = listOf("debug", "release")
require(selected in variants) { "Unknown ffmVariant $selected. Choose one of $variants" }
for (variant in variants) {
    val block = if (variant == "release") "ffm" else "ffm_$variant"
    val desktopJar = tasks.register<Jar>("${block}_desktop_jar") {
        archiveBaseName.set("testlib-ffm")
        archiveClassifier.set(if (variant == "release") host else "$host-$variant")
        from(provider { builder.tasks.getByName("ffm_${variant}_compile_shared").outputs.files.singleFile.resolve(binary) })
    }
    if (variant == selected) {
        tasks.jar { mustRunAfter(desktopJar) }
        configurations.runtimeElements {
            outgoing.artifact(providers.provider { desktopJar.get().archiveFile.get().asFile })
        }
    }
}
