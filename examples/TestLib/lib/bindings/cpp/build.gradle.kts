plugins { `java-library` }

tasks.compileJava { options.release.set(17) }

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

val installs = builder.layout.buildDirectory.dir("jParser")

tasks.register<Jar>("cpp_shared_sdk_jar") {
    archiveBaseName.set("testlib-cpp")
    archiveClassifier.set("$host-shared")
    from(installs.map { it.file("shared/$binary") })
}

val staticTargets = mapOf(
    host to "static",
    "android-arm64-v8a" to "android-arm64-v8a-static",
    "android-armeabi-v7a" to "android-armeabi-v7a-static",
    "android-x86" to "android-x86-static",
    "android-x86_64" to "android-x86_64-static",
    "ios-arm64" to "ios-arm64-static",
    "ios-simulator-arm64" to "ios-simulator-arm64-static",
    "ios-simulator-x86_64" to "ios-simulator-x86_64-static",
    "web" to "web_static"
)

for ((platform, directory) in staticTargets) {
    val name = if (platform == host) "static_sdk" else "${platform.replace('-', '_')}_static"
    tasks.register<Jar>("cpp_${name}_jar") {
        archiveBaseName.set("testlib-cpp")
        archiveClassifier.set("$platform-static")
        from(installs.map { it.dir(directory) })
    }
}
