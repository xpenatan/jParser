plugins { `java-library` }

tasks.compileJava { options.release.set(17) }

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

val selected = providers.gradleProperty("jniVariant").getOrElse("release")
val androidAbis = listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")

for (variant in listOf("debug", "release")) {
    val block = if (variant == "release") "jni" else "jni_$variant"
    val suffix = if (variant == "release") "" else "-$variant"
    val desktopJar = tasks.register<Jar>("${block}_desktop_jar") {
        archiveBaseName.set("corelib-jni")
        archiveClassifier.set(host + suffix)
        from(provider { builder.tasks.getByName("jni_${variant}_compile_shared").outputs.files.singleFile.resolve(binary) })
    }

    if (variant == selected) {
        tasks.jar { mustRunAfter(desktopJar) }
        configurations.runtimeElements {
            outgoing.artifact(providers.provider { desktopJar.get().archiveFile.get().asFile })
        }
    }

    for (abi in androidAbis) {
        val target = "android-$abi".replace('-', '_')
        tasks.register<Jar>("${block}_${target}_jar") {
            archiveBaseName.set("corelib-jni")
            archiveClassifier.set("android-$abi$suffix")
            val compile = "jni_${variant}_${target}_compile_shared"
            from(provider { builder.tasks.getByName(compile).outputs.files.singleFile.resolve("lib/libcorelib.so") }) {
                into("lib/$abi")
            }
        }
    }
}
