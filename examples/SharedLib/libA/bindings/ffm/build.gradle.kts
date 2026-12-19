plugins { `java-library` }

val builder = parent!!.parent!!.project("builder")
val arch = when (val cpu = System.getProperty("os.arch").lowercase()) {
    "amd64" -> "x86_64"
    "arm64" -> "aarch64"
    else -> cpu
}
val desktop = when (System.getProperty("os.name").substringBefore(' ')) {
    "Windows" -> "windows-$arch" to "bin/corelib.dll"
    "Mac" -> "macos-$arch" to "lib/libcorelib.dylib"
    "Linux" -> "linux-$arch" to "lib/libcorelib.so"
    else -> error("Unsupported desktop host")
}
val host = desktop.first
val binary = desktop.second

val desktopJar = tasks.register<Jar>("ffm_desktop_jar") {
    archiveBaseName.set("corelib-ffm")
    archiveClassifier.set(host)
    // JNI and FFM share a binary when their compiler inputs match.
    from(provider {
        val compile = builder.tasks.findByName("ffm_compile_shared") ?: builder.tasks.getByName("jni_compile_shared")
        compile.outputs.files.singleFile.resolve(binary)
    })
}

tasks.jar { mustRunAfter(desktopJar) }
configurations.runtimeElements {
    outgoing.artifact(providers.provider { desktopJar.get().archiveFile.get().asFile })
}
