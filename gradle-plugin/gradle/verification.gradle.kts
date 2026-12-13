import com.github.xpenatan.jparser.builder.cmake.EmscriptenToolchain
import com.github.xpenatan.jparser.generator.BindingVerifier
import com.github.xpenatan.jparser.gradle.JParserExtension
import com.github.xpenatan.jparser.model.RecipeIO
import com.google.gson.JsonParser
import java.io.ByteArrayOutputStream
import java.net.URLClassLoader
import java.nio.file.Files
import java.security.MessageDigest
import java.util.jar.JarEntry
import java.util.jar.JarFile
import java.util.jar.JarOutputStream
import java.util.Properties

val checkout = rootDir
val output = rootProject.layout.buildDirectory.get().asFile
val qa = output.resolve("qa")
val toolsRepo = output.resolve("snapshot-deploy")
val exampleRepo = output.resolve("testlib-repo")
val snapshot = version.toString()
val testlibSdk = ":examples:TestLib:lib:builder:stageNativeSdk"
val windows = System.getProperty("os.name").startsWith("Windows")
val mac = System.getProperty("os.name").startsWith("Mac")
val nativeName = System.mapLibraryName("testlib")
val wrapper = checkout.resolve(if (windows) "gradlew.bat" else "gradlew")

fun gradleCommand(task: String) = if (windows) listOf("cmd", "/d", "/c", wrapper.absolutePath, task)
    else listOf("sh", wrapper.absolutePath, task)
fun command(dir: File, command: List<String>, environment: Map<String, String> = emptyMap()): String {
    val process = ProcessBuilder(command).directory(dir).redirectErrorStream(true)
    val env = process.environment()
    env.putAll(environment)
    for (i in 0 until (env["GIT_CONFIG_COUNT"]?.toInt() ?: 0)) {
        if (env.containsKey("GIT_CONFIG_KEY_$i")) env.putIfAbsent("GIT_CONFIG_VALUE_$i", "")
    }
    val child = process.start()
    val report = child.inputStream.bufferedReader().use { it.readText() }
    check(child.waitFor() == 0) { "$command in $dir\n$report" }
    return report
}

fun imports(binary: File) = command(binary.parentFile, when {
    windows -> listOf("objdump", "-p", binary.absolutePath)
    mac -> listOf("otool", "-L", binary.absolutePath)
    else -> listOf("readelf", "-d", binary.absolutePath)
})

tasks.register("verifyCombinedBinaryContents") {
    group = "verification"
    val platforms = project(":examples:SharedLib:app:platform")
    val launchers = listOf("desktop:jni", "desktop:ffm").map { platforms.project(it) }
    val payloads = launchers.map { it.tasks.named("assembleCombinedNatives") }
    inputs.files(payloads)
    doLast {
        val members = listOf("corelib", "writer", "reader", "label")
        for ((game, task) in launchers.zip(payloads)) {
            val file = task.get().outputs.files.singleFile
            JarFile(file).use { jar ->
                val entries = jar.entries().asSequence().map { it.name }.toList()
                check(entries.none { it.endsWith(".class") }) { "Unexpected Java classes in $file" }
                val native = System.mapLibraryName("game_native")
                val binary = entries.single { it.endsWith("/$native") }
                val dir = temporaryDir.resolve(game.name).apply { mkdirs() }
                val extracted = dir.resolve(native)
                jar.getInputStream(jar.getJarEntry(binary)).use { input ->
                    extracted.outputStream().use { input.copyTo(it) }
                }
                val dependencies = imports(extracted)
                for (id in members) {
                    check(!dependencies.contains(System.mapLibraryName(id), ignoreCase = true)) { "$native imports bundled $id" }
                    val mapping = jar.getJarEntry(binary.substringBeforeLast('/') + "/$id.provider")
                    check(jar.getInputStream(mapping).bufferedReader().use { it.readText() } == native)
                }
            }
        }
    }
}
tasks.named("verifyCombinedNatives") { dependsOn("verifyCombinedBinaryContents") }

val fixtures = file("fixtures")
val fixtureBuild = layout.buildDirectory.dir("fixtures").get().asFile
val nativeTests = fixtures.resolve("native")
val cBuild = fixtureBuild.resolve("abi")
val sdk = checkout.resolve("examples/TestLib/lib/builder/build/jParser/static")
val configureC = tasks.register<Exec>("configureNativeCCheck") {
    dependsOn(":examples:TestLib:lib:builder:buildNativeStatic")
    commandLine("cmake", "-S", nativeTests.resolve("abi"), "-B", cBuild, "-DCMAKE_BUILD_TYPE=Release", "-DSDK=" + sdk.invariantSeparatorsPath)
}
val buildC = tasks.register<Exec>("buildNativeCCheck") {
    dependsOn(configureC)
    commandLine("cmake", "--build", cBuild, "--config", "Release")
}
tasks.register<Exec>("verifyNativeC") {
    group = "verification"
    dependsOn(buildC)
    commandLine("ctest", "--test-dir", cBuild, "-C", "Release", "--output-on-failure")
}

val publishedGame = qa.resolve("published/game")
val sharedNativeGame = qa.resolve("native/shared-game")
val browserClasspath = extensions.getByType<SourceSetContainer>().getByName("browserCheck").runtimeClasspath
fun browserCheck(owner: Project, name: String, distribution: Any, target: String, directory: File) =
    owner.tasks.register<JavaExec>(name) {
        group = "verification"
        dependsOn(distribution)
        classpath = browserClasspath
        mainClass.set("demo.tools.BrowserCheck")
        args(target, directory)
        environment("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")
    }

for (sample in project(":examples").childProjects.values.filter { "app" in it.childProjects }) {
    val platform = sample.project("app:platform")
    fun consoleCheck(launcher: Project, taskName: String, run: String) {
        launcher.tasks.register<JavaExec>(taskName) {
            group = "verification"
            val app = launcher.tasks.named<JavaExec>(run).get()
            classpath = app.classpath
            mainClass.set(app.mainClass)
            val console = ByteArrayOutputStream()
            standardOutput = console
            doLast {
                val result = console.toString(Charsets.UTF_8).trim()
                check(result == "pass") { "Expected pass from ${app.mainClass.get()}, got: $result" }
                logger.lifecycle(result)
            }
            javaLauncher.set(app.javaLauncher)
            args(app.args.orEmpty())
            jvmArgs(app.jvmArgs.orEmpty())
            jvmArguments.set(app.jvmArguments)
            environment(app.environment)
        }
    }
    for (backend in listOf("desktop:jni", "desktop:ffm")) {
        val launcher = platform.project(backend)
        consoleCheck(launcher, "checkGame", "run")
        consoleCheck(launcher, "checkCombinedGame", "runCombined")
    }
    for (target in listOf("js", "wasm")) {
        val web = platform.project("web:$target")
        browserCheck(web, "checkGame", "assembleWeb", target, web.layout.buildDirectory.dir("dist/run").get().asFile)
    }
}

tasks.named("verifyExamples") {
    doLast {
        for (sample in project(":examples").childProjects.values.filter { "app" in it.childProjects }) {
            val sources = sample.file("app/core/src/main/resources")
            for (target in listOf("js", "wasm")) {
                val web = sample.project("app:platform:web:$target")
                val distribution = web.layout.buildDirectory.dir("dist/run").get().asFile
                for (name in listOf("index.html", "main.js")) {
                    check(!web.file("src/main/resources/$name").exists() &&
                            Files.mismatch(sources.resolve(name).toPath(), distribution.resolve(name).toPath()) == -1L) {
                        "Expected ${web.path} to use the shared $name from $sources"
                    }
                }
                val entry = "main.js"
                check(distribution.resolve(entry).isFile && entry in distribution.resolve("index.html").readText()) {
                    "Expected ${web.path} to launch $entry in $distribution"
                }
                if (target == "js") check(distribution.walkTopDown().none { it.extension == "wasm" }) {
                    "The JavaScript distribution contains a Wasm binary: $distribution"
                }
            }
        }
        val api = "demo/testlib/TestLib.class"
        val holder = "demo/testlib/natives/TestLibNatives.class"
        fun contains(entry: File, name: String): Boolean = when {
            entry.isDirectory -> entry.resolve(name).isFile
            entry.isFile && entry.extension == "jar" -> JarFile(entry).use { it.getJarEntry(name) != null }
            else -> false
        }
        for (platform in listOf("desktop:jni", "desktop:ffm")) {
            val launcher = project(":examples:TestLib:app:platform:$platform")
            val main = launcher.extensions.getByType<SourceSetContainer>().getByName("main")
            val owners = main.runtimeClasspath.files.filter { contains(it, api) }
            check(owners.size == 1 && contains(owners.single(), holder)) {
                "$platform must supply one concrete TestLib implementation. Found $owners"
            }
            val loaders = main.runtimeClasspath.files.filter { contains(it, "com/github/xpenatan/jparser/loader/JParserLibraryLoader.class") }
            check(loaders.size == 1) { "$platform must supply one common library loader. Found $loaders" }
        }
    }
}

fun verifyFfmSdkFailure(game: Project, taskName: String, library: String, vararg diagnostic: String, missingBinary: Boolean = false) =
    game.tasks.register<JavaExec>(taskName) {
        group = "verification"
        val launcher = game.tasks.named<JavaExec>("run").get()
        val sdk = launcher.classpath.filter { it.name.startsWith("$library-ffm-") && it.name.endsWith("-${com.github.xpenatan.jparser.builder.Builder.hostPlatform()}.jar") }
        val replacement = temporaryDir.resolve("sdk")
        inputs.files(sdk)
        classpath = launcher.classpath.minus(sdk) + game.files(replacement)
        mainClass.set(launcher.mainClass)
        javaLauncher.set(launcher.javaLauncher)
        jvmArgs(game.extensions.getByType<JavaApplication>().applicationDefaultJvmArgs)
        workingDir(launcher.workingDir)

        doFirst {
            game.sync { from(game.zipTree(sdk.singleFile)); into(replacement) }
            val binary = replacement.resolve(System.mapLibraryName(library))
            if (missingBinary) {
                Files.delete(binary.toPath())
            } else {
                val bytes = binary.readBytes()
                val fingerprint = URLClassLoader(launcher.classpath.files.map { it.toURI().toURL() }.toTypedArray(), null).use { loader ->
                    val marker = loader.getResource("META-INF/jparser/libraries/$library.properties") ?: error("Missing $library binding")
                    Properties().apply { marker.openStream().use(::load) }.getProperty("abi")
                }
                val offset = bytes.toString(Charsets.ISO_8859_1).indexOf(fingerprint)
                check(offset >= 0) { "Cannot find the SDK fingerprint in $binary" }
                bytes[offset] = (if (fingerprint.first() == '0') '1' else '0').code.toByte()
                binary.writeBytes(bytes)
            }
        }

        val console = ByteArrayOutputStream()
        standardOutput = console
        errorOutput = console
        isIgnoreExitValue = true
        doLast {
            val report = console.toString(Charsets.UTF_8)
            val reason = report.lineSequence().firstOrNull { line -> diagnostic.all { it in line } }
            check(executionResult.get().exitValue != 0 && reason != null && "fail" in report.lineSequence() && "pass" !in report.lineSequence()) {
                "Expected ${launcher.mainClass.get()} to reject the SDK with ${diagnostic.joinToString()}.\n$report"
            }
            logger.lifecycle("${launcher.mainClass.get()}: ${reason.trim()}")
        }
    }

val testlibFfm = project(":examples:TestLib:app:platform:desktop:ffm")
val wrongAbi = verifyFfmSdkFailure(testlibFfm, "verifyWrongAbiSdk", "testlib", "UnsatisfiedLinkError: testlib FFM ABI mismatch")
val missingLibrary = verifyFfmSdkFailure(testlibFfm, "verifyMissingLibrarySdk", "testlib",
    "FileNotFoundException: /$nativeName", missingBinary = true)
val conflictingProvider = testlibFfm.tasks.register<JavaExec>("verifyConflictingRuntimeProviders") {
    val separate = testlibFfm.tasks.named<JavaExec>("run").get()
    val combined = testlibFfm.tasks.named<JavaExec>("runCombined").get()
    classpath = separate.classpath + combined.classpath
    mainClass.set(separate.mainClass)
    jvmArgs(testlibFfm.extensions.getByType<JavaApplication>().applicationDefaultJvmArgs)
    val console = ByteArrayOutputStream()
    errorOutput = console
    isIgnoreExitValue = true
    doLast {
        check(executionResult.get().exitValue != 0 && "Conflicting native providers for testlib" in console.toString(Charsets.UTF_8))
    }
}
testlibFfm.tasks.register("verifyDistributionFailures") { dependsOn(wrongAbi, missingLibrary, conflictingProvider) }
verifyFfmSdkFailure(project(":examples:SharedLib:app:platform:desktop:ffm"), "verifyWrongCoreAbiSdk", "corelib",
    "UnsatisfiedLinkError: writer FFM ABI mismatch", "dependency corelib ABI mismatch")

tasks.register("verifyGameBindingHeadings") {
    group = "verification"
    dependsOn("preparePublishedGameStaticSdk")
    doLast {
        val out = publishedGame.resolve("platform/desktop/cpp/build")
        val generated = out.resolve("generated/jparser/jnative")
        val recipe = RecipeIO.read(generated.resolve("resolved/testlib.json").toPath())
        val changed = temporaryDir.resolve("bindings")
        project.sync { from(generated); into(changed) }
        val header = out.resolve("jparser/static/sdk/testlib/include/testlib/abi.h")
        fun verify(abi: File) = BindingVerifier.verify(recipe, "JNATIVE", changed.toPath(), abi.toPath())
        verify(header)
        val source = changed.resolve("java/demo/testlib/natives/TestLibNatives.java")
        val original = source.readText()
        val wrongHeader = temporaryDir.resolve("abi.h")
        wrongHeader.writeText(header.readText().replace("jp_testlib_v1_take_error", "other_error"))
        val addSymbol = recipe.operations().single { it.owner() == "MethodTest" && it.name() == "add" }.symbol()
        val mutations = listOf(
            original.replace("$addSymbol(self, delta);", "$addSymbol(delta, self);") to header,
            original.replace("@NativeImport(\"jp_testlib_v1_take_error\")", "@NativeImport(\"other_error\")") to header,
            original to wrongHeader
        )
        for ((body, abi) in mutations) {
            source.writeText(body)
            val failure = runCatching { verify(abi) }.exceptionOrNull()
            check(failure is IllegalArgumentException && "[JNATIVE]" in failure.message.orEmpty()) {
                "Expected an inconsistent jNative binding to fail: $failure"
            }
        }
    }
}

tasks.register("verifyExtensionBinaries") {
    group = "verification"
    dependsOn("verifySharedLibJNativeStatic")
    val extensions = mapOf("libB" to "writer", "libC" to "reader")
    for (module in extensions.keys) {
        dependsOn(":examples:SharedLib:$module:builder:buildNativeShared", ":examples:SharedLib:$module:builder:buildNativeStatic")
    }
    doLast {
        for ((module, id) in extensions) {
            val base = checkout.resolve("examples/SharedLib/$module/builder/build/jParser")
            val archive = base.resolve("static/lib/" + if (windows) "$id.lib" else "lib$id.a")
            val members = command(base, listOf("ar", "t", archive.absolutePath)).lines().filter(String::isNotBlank)
            val core = Regex("""(?i)(state|corelib)(\.cpp)?\.(obj|o)""")
            check(members.isNotEmpty() && members.none { core.matches(it.substringAfterLast('/').substringAfterLast('\\')) })
            val binary = base.resolve(if (windows) "shared/bin" else "shared/lib").resolve(System.mapLibraryName(id))
            check(System.mapLibraryName("corelib") in imports(binary)) { "$id must import corelib" }
        }
        val maps = fileTree(sharedNativeGame.resolve("platform/desktop/cpp/build/jnative/static")) {
            include("**/shared-game.map", "**/cpp.map")
        }
        val getter = Regex("""(?:0x[0-9a-fA-F]+|[0-9a-fA-F]+:[0-9a-fA-F]+)\s+(?:[^\s]+\s+)*?_?jp_corelib_v1_get(?:\s|$)""")
        check(maps.any { it.readLines().count(getter::containsMatchIn) == 1 }) { "Expected one core getter in $maps" }
    }
}

val catalog = checkout.resolve("gradle/libs.versions.toml")
val consumerId = "com.github.xpenatan.jParser.consumer"
val libraryId = "com.github.xpenatan.jParser"
val pluginIds = listOf(libraryId, consumerId)
fun literal(value: String) = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$") + "\""
fun pathLiteral(file: File) = literal(file.absoluteFile.invariantSeparatorsPath)

// Only distribution tests need a second build. Materialize it under build/qa,
// so Gradle import and ordinary example launches always use the checkout's settings.
fun externalSettings(name: String, modules: List<String>, packages: File, source: File? = null, sample: String = "testlib") = buildString {
    appendLine("pluginManagement {")
    appendLine("    repositories {")
    appendLine("        maven { url = uri(${pathLiteral(toolsRepo)}) }")
    appendLine("        mavenCentral(); gradlePluginPortal()")
    appendLine("    }")
    appendLine("    plugins {")
    for (id in pluginIds) appendLine("        id(${literal(id)}) version ${literal(snapshot)}")
    appendLine("    }\n}")
    appendLine("rootProject.name = ${literal(name)}")
    for (module in modules) appendLine("include(${literal(module)})")
    appendLine("dependencyResolutionManagement { repositories {")
    appendLine("    maven { url = uri(${pathLiteral(packages)}); content { includeGroup(\"example.$sample\") } }")
    appendLine("    maven { url = uri(${pathLiteral(toolsRepo)}); content { includeGroup(\"com.github.xpenatan.jParser\") } }")
    appendLine("    mavenCentral()")
    appendLine("    maven { url = uri(\"https://central.sonatype.com/repository/maven-snapshots/\"); content { includeGroup(\"com.github.xpenatan.jNative\") } }")
    appendLine("} }")
    if (source != null) {
        appendLine("includeBuild(${pathLiteral(source)}) {")
        appendLine("    name = \"${sample}Source\"")
        appendLine("    dependencySubstitution { substitute(module(\"example.$sample:core\")).using(project(\":core\")) }")
        appendLine("}")
    }
}

fun exampleProject(sample: String): Project = when (sample) {
    "testlib" -> project(":examples:TestLib")
    "manual" -> project(":examples:ManualLib")
    "shared" -> project(":examples:SharedLib")
    else -> error("Unknown verification example $sample")
}

fun libraryWorkspace(task: String, directory: File, sample: String = "testlib", packages: File = exampleRepo, prebuilt: String? = null) =
    tasks.register<Sync>(task) {
        val root = exampleProject(sample).project("lib")
        val library = root.projectDir
        // Scanning the whole library can cache empty core and binding source trees before generation.
        val leaves = root.subprojects.filter { it.buildFile.isFile }
        for (module in leaves) {
            from(module.buildFile) { into(module.projectDir.relativeTo(library).invariantSeparatorsPath) }
        }
        if (prebuilt == null) from(root.file("base/src")) { into("base/src") }
        from(root.file("builder/src")) {
            into("builder/src")
            if (prebuilt != null) include("**/*.idl")
        }
        val modules = leaves.map { it.path.removePrefix(root.path) }.sorted()
        val settings = externalSettings("$sample-library", modules, packages, sample = sample)
        val rootScript = """
            allprojects {
                group = "example.$sample"
                version = "0.1.0"
                pluginManager.withPlugin("maven-publish") {
                    extensions.configure<PublishingExtension> {
                        repositories.maven { name = "staging"; url = uri(${pathLiteral(packages)}) }
                    }
                }
            }
        """.trimIndent()
        inputs.property("settings", settings)
        inputs.property("buildScript", rootScript)
        if (prebuilt != null) inputs.file(nativeTests.resolve("prebuilt/$prebuilt.gradle.kts"))
        into(directory)
        preserve { include("**/build/**", "**/.gradle/**", "**/.kotlin/**") }
        doLast {
            directory.resolve("settings.gradle.kts").writeText(settings)
            directory.resolve("build.gradle.kts").writeText(rootScript)
            if (prebuilt != null) directory.resolve("builder/build.gradle.kts").writeText(
                library.resolve("builder/build.gradle.kts").readText() + "\n" + nativeTests.resolve("prebuilt/$prebuilt.gradle.kts").readText()
            )
        }
    }

fun gameWorkspace(task: String, directory: File, packages: File = exampleRepo, source: File? = null,
                  platforms: List<String> = listOf("desktop/jni", "desktop/cpp"), sample: String = "testlib") =
    tasks.register<Sync>(task) {
        from(exampleProject(sample).file("app")) {
            include("core/**")
            platforms.filterNot { it == "desktop/cpp" }.forEach { include("platform/$it/**") }
            exclude("**/build/**", "**/.gradle/**", "**/.kotlin/**")
        }
        if ("desktop/cpp" in platforms) {
            from(nativeTests.resolve("cpp/$sample")) { into("platform/desktop/cpp/src/main/java") }
            val script = if (sample == "shared") "shared.gradle.kts" else "launcher.gradle.kts"
            from(nativeTests.resolve("cpp/$script")) {
                into("platform/desktop/cpp")
                rename { "build.gradle.kts" }
            }
        }
        from(catalog) { into("gradle") }
        val modules = listOf(":core") + platforms.map { ":platform:" + it.replace('/', ':') }
        val settings = externalSettings("$sample-game", modules, packages, source, sample)
        val sourceBinding = if (source == null) "" else """
            project(":platform:desktop:cpp") {
                pluginManager.withPlugin("$consumerId") {
                    extensions.configure<com.github.xpenatan.jparser.gradle.GameExtension> {
                        fromSource("$sample", "${sample}Source")
                    }
                }
            }
        """.trimIndent()
        val rootScript = "plugins { id(\"$consumerId\") apply false }\n" + sourceBinding
        inputs.property("settings", settings)
        inputs.property("buildScript", rootScript)
        into(directory)
        preserve { include("**/build/**", "**/.gradle/**", "**/.kotlin/**") }
        doLast {
            directory.resolve("settings.gradle.kts").writeText(settings)
            directory.resolve("build.gradle.kts").writeText(rootScript)
        }
    }

fun externalTask(owner: Project, name: String, directory: File, task: String, vararg prerequisites: Any) =
    owner.tasks.register<Exec>(name) {
        group = "verification"
        dependsOn(":prepareSnapshot", *prerequisites)
        workingDir(directory)
        commandLine(gradleCommand(task))
    }

val standalone = qa.resolve("standalone-testlib/lib/builder")
val standaloneInputs = tasks.register<Sync>("prepareStandaloneBuilder") {
    val fixture = fixtures.resolve("standalone")
    val sample = project(":examples:TestLib")
    into("builder") {
        from(sample.file("lib/builder/src/main")) { into("src/main") }
        from(fixture.resolve("java")) { into("src/main/java") }
        from(sample.file("app/core/src/main/java")) { into("game-src/core") }
        from(nativeTests.resolve("cpp/testlib")) { into("game-src/desktop/cpp") }
        for (platform in listOf("desktop/jni", "desktop/ffm")) {
            from(sample.file("app/platform/$platform/src/main/java")) { into("game-src/$platform") }
        }
        from(fixture.resolve("loader")) { into("game-src/loader") }
        from(catalog) { into("gradle") }
        from(fixture.resolve("standalone.gradle.kts")) { rename { "build.gradle.kts" } }
    }
    into(standalone.parentFile)
    preserve { include("builder/build/**", "builder/.gradle/**", "builder/.kotlin/**", "core/**", "bindings/**") }
    val settings = """
        rootProject.name = "standalone-testlib"
        dependencyResolutionManagement { repositories {
            maven { url = uri(${pathLiteral(toolsRepo)}); content { includeGroup("com.github.xpenatan.jParser") } }
            mavenCentral()
            maven { url = uri("https://central.sonatype.com/repository/maven-snapshots/"); content { includeGroup("com.github.xpenatan.jNative") } }
        } }
    """.trimIndent()
    inputs.property("settings", settings)
    inputs.property("sdkVersion", snapshot)
    doLast {
        standalone.resolve("settings.gradle.kts").writeText(settings)
        standalone.resolve("gradle.properties").writeText("sdkVersion=$snapshot\n")
    }
}
val standaloneGame = externalTask(project, "runStandaloneBuilderGame", standalone, ":checkBuilder", standaloneInputs)
tasks.register("verifyStandaloneBuilder") {
    group = "verification"
    description = "Runs TestLib with the published Builder SDK and compares its library and game bindings with Gradle."
    val library = project(":examples:TestLib:lib:builder")
    dependsOn(standaloneGame, library.path + ":generateBindings", "verifyPublishedGamePlugin")
    doLast {
        fun compare(first: File, second: File) {
            fun files(root: File) = root.walkTopDown().filter(File::isFile).associateBy { it.relativeTo(root).invariantSeparatorsPath }
            val expected = files(first)
            val actual = files(second)
            check(expected.isNotEmpty() && expected.keys == actual.keys) { "Generated file sets differ: $first and $second" }
            for ((name, file) in expected) {
                check(Files.mismatch(file.toPath(), actual.getValue(name).toPath()) == -1L) { "Different binding: $name" }
            }
            logger.lifecycle("Matched ${expected.size} generated files in $second")
        }
        compare(library.layout.buildDirectory.dir("generated/jparser").get().asFile, standalone.resolve("build/standalone/generated/jparser"))
        for (module in listOf("core", "bindings/jni", "bindings/ffm", "bindings/web", "bindings/cpp")) {
            val sources = "../$module/src/main/java"
            compare(library.projectDir.resolve(sources), standalone.resolve(sources))
        }
        compare(publishedGame.resolve("platform/desktop/cpp/build/generated/jparser/jnative"), standalone.resolve("build/game/bindings"))
    }
}

val isolatedGame = gameWorkspace("prepareIsolatedGame", publishedGame,
    platforms = listOf("desktop/jni", "desktop/ffm", "web/js", "web/wasm", "desktop/cpp"))
externalTask(project, "preparePublishedGameStaticSdk", publishedGame, ":platform:desktop:cpp:prepareJNativeStaticSdk",
    isolatedGame, ":examples:TestLib:lib:builder:stageNativeStatic")
val publishedJni = externalTask(project, "verifyPublishedTestLibJni", publishedGame, ":platform:desktop:jni:run",
    isolatedGame, ":examples:TestLib:lib:builder:stageJni")
val publishedFfm = externalTask(project, "verifyPublishedTestLibFfm", publishedGame, ":platform:desktop:ffm:run",
    isolatedGame, ":examples:TestLib:lib:builder:stageFfm")
fun publishedBrowser(target: String): TaskProvider<JavaExec> {
    val title = "TestLibWeb" + target.replaceFirstChar(Char::uppercaseChar)
    val stage = if (target == "js") "stageWebJs" else "stageWeb"
    val build = externalTask(project, "assemblePublished$title", publishedGame, ":platform:web:$target:assembleWeb",
        isolatedGame, ":examples:TestLib:lib:builder:$stage")
    return browserCheck(project, "verifyPublished$title", build, target, publishedGame.resolve("platform/web/$target/build/dist/run"))
}
val publishedJs = publishedBrowser("js")
val publishedWasm = publishedBrowser("wasm")

val publishedCombined = listOf("jni", "ffm").map { backend ->
    val adapter = backend.replaceFirstChar(Char::uppercaseChar)
    val builder = ":examples:TestLib:lib:builder:"
    externalTask(project, "verifyPublishedCombinedDesktop$adapter", publishedGame, ":platform:desktop:$backend:runCombined",
        isolatedGame, builder + "stage" + adapter, builder + "stageNativeStatic")
}
val publishedSharedWebGame = qa.resolve("published/shared-web")
val publishedSharedWebInputs = gameWorkspace("preparePublishedSharedWeb", publishedSharedWebGame,
    platforms = listOf("web/js", "web/wasm"), sample = "shared")
val publishedSharedWeb = externalTask(project, "assemblePublishedSharedWeb", publishedSharedWebGame,
    ":platform:web:js:assembleWeb", publishedSharedWebInputs)
publishedSharedWeb.configure {
    args(":platform:web:wasm:assembleWeb")
    dependsOn(listOf("libA", "libB", "libC", "libD").map { ":examples:SharedLib:$it:builder:stageWeb" })
}
val publishedSharedBrowsers = listOf("js", "wasm").map { target ->
    browserCheck(project, "verifyPublishedSharedWeb" + target.replaceFirstChar(Char::uppercaseChar), publishedSharedWeb,
        target, publishedSharedWebGame.resolve("platform/web/$target/build/dist/run"))
}
tasks.register("verifyPublishedNativePackaging") {
    group = "verification"
    dependsOn(publishedSharedBrowsers, publishedCombined, publishedJni, publishedFfm, publishedJs, publishedWasm, "verifyDesktopJniProjectDependency")
    dependsOn(":examples:TestLib:lib:builder:stageNativeWebStatic", ":examples:TestLib:lib:builder:stageCpp")
    doLast {
        val platform = com.github.xpenatan.jparser.builder.Builder.hostPlatform()
        val version = "0.1.0"
        val repo = exampleRepo.resolve("example/testlib")
        fun payload(jar: File) = JarFile(jar).use { archive ->
            archive.entries().asSequence().filterNot { it.isDirectory || it.name == "META-INF/MANIFEST.MF" }.map { it.name }.toList()
        }
        fun artifact(id: String, ext: String) = repo.resolve("$id/$version/$id-$version.$ext")
        fun entries(id: String) = JarFile(artifact(id, "jar")).use { jar ->
            jar.entries().asSequence().filterNot { it.isDirectory }.map { it.name }.toList()
        }
        for (backend in listOf("jni", "ffm")) {
            val id = "testlib-$backend"
            val files = entries(id)
            val marker = "META-INF/jparser/libraries/testlib.properties"
            check(marker in files && "demo/testlib/TestLib.class" in files && "demo/testlib/natives/TestLibNatives.class" in files &&
                    files.all { it.endsWith(".class") || it == "META-INF/MANIFEST.MF" || it == marker || it == "META-INF/proguard/jparser-testlib.pro" }) {
                "Expected a Java-only binding in $id, found $files"
            }
            val pom = artifact(id, "pom").readText()
            check("<artifactId>core</artifactId>" !in pom) { "$id depends on the compile-only core" }
            check("testlib-runtime-" !in pom && "testlib-native-" !in pom) { "Unexpected native dependency in $id" }
            val module = project(":examples:TestLib:lib:bindings:$backend")
            val classifier = "$id-$version-$platform.jar"
            val hostJar = repo.resolve("$id/$version/$classifier")
            check(Files.mismatch(module.tasks.named<Jar>("desktopJar").get().archiveFile.get().asFile.toPath(), hostJar.toPath()) == -1L)
            check(payload(hostJar) == listOf(nativeName))
        }
        check("native/jp_demo_testlib_testlib.h" in entries("testlib-cpp"))
        for (linkage in listOf("static", "shared")) {
            val cpp = project(":examples:TestLib:lib:bindings:cpp")
            val jar = cpp.tasks.named<Jar>("${linkage}SdkJar").get().archiveFile.get().asFile
            val published = repo.resolve("testlib-cpp/$version/testlib-cpp-$version-$platform-$linkage.jar")
            check(Files.mismatch(jar.toPath(), published.toPath()) == -1L)
            if (linkage == "shared") {
                check(payload(published) == listOf(nativeName))
            } else {
                val binaries = if (windows) "lib/testlib.lib" else "lib/libtestlib.a"
                val files = payload(published)
                check(listOf(binaries, "include/testlib/TestLib.hpp", "include/testlib/abi.h", "include/jp_demo_testlib_testlib.h",
                    "sdk.properties", "link-options.txt", "META-INF/jparser/recipes/testlib.json").all { it in files })
                check(files.toSet() == payload(artifact("testlib-native-$platform-static", "jar")).toSet())
            }
        }
        val desktop = entries("testlib-runtime-$platform")
        fun webEntries(classifier: String): List<String> {
            val module = project(":examples:TestLib:lib:bindings:web")
            val jar = module.tasks.named<Jar>("${classifier}Jar").get().archiveFile.get().asFile
            val staged = repo.resolve("testlib-web/$version/testlib-web-$version-$classifier.jar")
            check(Files.mismatch(jar.toPath(), staged.toPath()) == -1L)
            return payload(jar)
        }
        val web = webEntries("wasm")
        val js = webEntries("js")
        check(js == listOf("testlib.js"))
        val archive = entries("testlib-native-$platform-static")
        val wasmArchive = entries("testlib-native-web-static")
        check((desktop + web + archive + wasmArchive).none { it.endsWith(".class") })
        check(desktop.any { it.endsWith("/$nativeName") } && desktop.none { it.endsWith(System.mapLibraryName("testlib_jni")) })
        check(web.sorted() == listOf("testlib.js", "testlib.wasm"))
        check("exports.def" in archive && "bridge/testlib_jni.cpp" in archive && "lib/libtestlib.a" in wasmArchive)
    }
}

val manualGame = qa.resolve("manual/game")
val manualInputs = gameWorkspace("preparePublishedManualGame", manualGame, platforms = listOf("desktop/cpp"), sample = "manual")
val publishedManual = externalTask(project, "verifyPublishedManualJNative", manualGame, ":platform:desktop:cpp:runJNativeStatic",
    manualInputs, ":examples:ManualLib:lib:builder:stageNativeStatic")
val publishedManualShared = externalTask(project, "verifyPublishedManualJNativeShared", manualGame, ":platform:desktop:cpp:runJNativeShared",
    manualInputs, ":examples:ManualLib:lib:builder:stageNativeShared")
tasks.named("verifyBindingsWithoutIdl") { dependsOn(publishedManual, publishedManualShared) }

val sourceLibrary = qa.resolve("source/lib")
val sourceGame = qa.resolve("source/game")
val sourceInputs = libraryWorkspace("prepareTestLibSourceLibrary", sourceLibrary)
val sourceGameInputs = gameWorkspace("prepareTestLibSourceGame", sourceGame, qa.resolve("source/empty-repository"), sourceLibrary)
val cppTask = ":platform:desktop:cpp:"
val localCppGame = qa.resolve("cpp-project")
val localCppInputs = libraryWorkspace("prepareCppProjectGame", localCppGame, packages = localCppGame.resolve("repository"))
localCppInputs.configure {
    from(checkout.resolve("examples/TestLib/app/core/src/main/java")) { into("game/src/cpp/java") }
    from(nativeTests.resolve("cpp/testlib")) { into("game/src/cpp/java") }
    from(nativeTests.resolve("cpp/local.gradle.kts")) { into("game"); rename { "build.gradle.kts" } }
    doLast { localCppGame.resolve("settings.gradle.kts").appendText("\ninclude(\":game\")\n") }
}
val localCpp = externalTask(project, "verifyCppProjectImplementation", localCppGame, ":game:runJNativeStatic", localCppInputs)
localCpp.configure { args(":game:runJNativeShared") }
val combinedSourceGame = qa.resolve("source/combined-game")
val combinedSourceInputs = gameWorkspace("prepareCombinedSourceGame", combinedSourceGame,
    qa.resolve("source/empty-repository"), platforms = listOf("desktop/jni"))
combinedSourceInputs.configure {
    eachFile { if (path.startsWith("platform/")) path = path.replaceFirst("platform/", "launchers/") }
    doLast {
        combinedSourceGame.resolve("settings.gradle.kts").appendText("\n" + """
            project(":platform").projectDir = file("launchers")
            project(":platform:desktop").projectDir = file("launchers/desktop")
            project(":platform:desktop:jni").projectDir = file("launchers/desktop/jni")
            includeBuild(${pathLiteral(sourceLibrary)}) {
                name = "testlibSource"
                dependencySubstitution {
                    substitute(module("example.testlib:core")).using(project(":core"))
                    substitute(module("example.testlib:testlib-jni")).using(project(":bindings:jni"))
                }
            }
        """.trimIndent() + "\n")
        combinedSourceGame.resolve("launchers/desktop/jni/build.gradle.kts").appendText("\n" + """
            jparserGame {
                fromSource("testlib", "testlibSource")
                useCombinedRuntime.set(!providers.gradleProperty("perLibrary").isPresent)
            }
        """.trimIndent() + "\n")
    }
}
val combinedFromSource = externalTask(project, "verifyCombinedFromSource", combinedSourceGame,
    ":platform:desktop:jni:run", combinedSourceInputs, sourceInputs)
combinedFromSource.configure {
    args(":platform:desktop:jni:installDist")
    doLast {
        val libs = combinedSourceGame.resolve("launchers/desktop/jni/build/install/jni/lib")
        check(libs.listFiles().orEmpty().count { it.name.startsWith("game_native-runtime-") } == 1)
        check(libs.listFiles().orEmpty().none { it.name.startsWith("testlib-runtime-") || it.name.startsWith("testlib-native-") })
    }
}
tasks.named("verifyPublishedNativePackaging") { dependsOn(combinedFromSource) }

val sourceTask = externalTask(project, "verifyPublishedBuilderPlugin", sourceLibrary, ":builder:generateBindings", sourceInputs)
val sourceJni = externalTask(project, "verifyDesktopJniProjectDependency", combinedSourceGame,
    ":platform:desktop:jni:run", combinedSourceInputs, sourceInputs)
sourceJni.configure {
    args("-PperLibrary=true")
    mustRunAfter(sourceTask, combinedFromSource)
}

val customLibrary = qa.resolve("custom-layout/lib")
val customRepository = qa.resolve("custom-layout/repository")
val foreignTarget = if (com.github.xpenatan.jparser.builder.Builder.hostPlatform() == "linux-aarch64") "linux-x86_64" else "linux-aarch64"
val importedJni = customLibrary.resolve("imports/manual-jni-0.1.0-$foreignTarget.jar")
val customLayoutInputs = libraryWorkspace("prepareCustomLibraryLayout", customLibrary, "manual", customRepository)
customLayoutInputs.configure {
    val manualApp = project(":examples:ManualLib:app")
    from(manualApp.file("core/src/main/java")) { into("game/src/main/java") }
    from(manualApp.file("platform/desktop/jni/src/main/java")) { into("game/src/main/java") }
    includeEmptyDirs = false
    eachFile {
        path = when {
            path.startsWith("bindings/") -> path.replaceFirst("bindings/", "adapters/")
            path.startsWith("base/") -> path.replaceFirst("base/", "inputs/")
            else -> path
        }
    }
    doLast {
        // A foreign package is opaque to the publisher. Its native code runs on its own host.
        importedJni.parentFile.mkdirs()
        JarOutputStream(importedJni.outputStream()).use { jar ->
            jar.putNextEntry(JarEntry("libmanual.so"))
            jar.write("foreign classifier selection fixture".toByteArray())
            jar.closeEntry()
        }
        val settings = customLibrary.resolve("settings.gradle.kts")
        settings.writeText(settings.readText().replace(":bindings:", ":adapters:") +
            "\nproject(\":base\").projectDir = file(\"inputs\")\n")
        settings.appendText("include(\":game\")\n")
        customLibrary.resolve("game/build.gradle.kts").writeText("""
            import com.github.xpenatan.jparser.builder.tool.LibraryBackend
            plugins {
                application
                id("com.github.xpenatan.jParser.consumer")
            }
            jparserGame { combinedBackend.set(LibraryBackend.JNI) }
            dependencies { implementation(project(":adapters:jni")) }
            application {
                mainClass.set("demo.game.JniMain")
                applicationDefaultJvmArgs = listOf("--enable-native-access=ALL-UNNAMED")
            }
        """.trimIndent())
        customLibrary.resolve("builder/build.gradle.kts").appendText("\n" + """
            jParser {
                bindingsModulePath.set("adapters")
                emscriptenDirectory.set(layout.buildDirectory.dir("browser"))
            }
        """.trimIndent() + "\n")
        customLibrary.resolve("adapters/jni/build.gradle.kts").appendText("\n" + """
            configurations.consumable("additionalDesktopNatives") {
                attributes.attribute(bindingTarget, "$foreignTarget")
                outgoing.artifact(file("../../imports/${importedJni.name}")) { classifier = "$foreignTarget" }
            }
        """.trimIndent())
        customLibrary.resolve("adapters/web/build.gradle.kts").writeText("""
            plugins { `java-library` }

            val jsJar = tasks.register<Jar>("jsJar") {
                dependsOn(":builder:buildNativeWebJs")
                archiveBaseName.set("manual-web")
                archiveClassifier.set("browser-js")
                from(project(":builder").layout.buildDirectory.file("browser/web_js/lib/manual.js"))
            }
            configurations.consumable("jsNatives") {
                attributes.attribute(Attribute.of("com.github.xpenatan.jparser.target", String::class.java), "js")
                outgoing.artifact(jsJar)
            }
        """.trimIndent())
    }
}
val verifyCustomLayout = externalTask(project, "verifyCustomLibraryLayout", customLibrary, ":builder:stageWeb", customLayoutInputs)
verifyCustomLayout.configure {
    args("--configure-on-demand", ":game:run", ":builder:stageJni", ":adapters:ffm:desktopJar", ":builder:buildNativeWeb", ":core:jar", ":adapters:jni:jar", ":adapters:ffm:jar")
    doLast {
        val web = customRepository.resolve("example/manual/manual-web/0.1.0")
        val webVariants = JsonParser.parseString(web.resolve("manual-web-0.1.0.module").readText())
            .asJsonObject.getAsJsonArray("variants").map { it.asJsonObject }
        val webTargets = webVariants.associateBy { it.getAsJsonObject("attributes").get("com.github.xpenatan.jparser.target").asString }
        check("wasm" !in webTargets && web.resolve("manual-web-0.1.0-browser-js.jar").isFile)
        check(webTargets.getValue("js").getAsJsonArray("files").single().asJsonObject.get("name").asString == "manual-web-0.1.0-browser-js.jar")
        val published = customRepository.resolve("example/manual/manual-jni/0.1.0")
        check(Files.mismatch(importedJni.toPath(), published.resolve(importedJni.name).toPath()) == -1L)
        val metadata = JsonParser.parseString(published.resolve("manual-jni-0.1.0.module").readText()).asJsonObject
        val targets = metadata.getAsJsonArray("variants").map { it.asJsonObject }.associate { variant ->
            val target = variant.getAsJsonObject("attributes").get("com.github.xpenatan.jparser.target").asString
            target to variant.getAsJsonArray("files").map { it.asJsonObject.get("name").asString }.toSet()
        }
        for (target in listOf(foreignTarget, com.github.xpenatan.jparser.builder.Builder.hostPlatform())) {
            check(targets[target] == setOf("manual-jni-0.1.0.jar", "manual-jni-0.1.0-$target.jar"))
        }
        check(customLibrary.resolve("builder/build/browser/web_js/lib/manual.js").isFile &&
            customLibrary.resolve("builder/build/browser/web_wasm/lib/manual.wasm").isFile) {
            "Expected both Emscripten targets under the configured output directory"
        }
        for (module in listOf("core", "adapters/jni", "adapters/ffm")) {
            check(customLibrary.resolve("$module/build/classes/java/main/demo/manual/MathLibrary.class").isFile) {
                "Missing compiled ManualLib facade in $module"
            }
        }
    }
}

// Exercise an external library that has migrated some Gradle names while using the same TestLib sources.
val migratedLibrary = qa.resolve("source/testlib-mixed-layout")
val migratedInputs = libraryWorkspace("prepareTestLibMixedLayout", migratedLibrary)
migratedInputs.configure {
    doLast {
        val settings = migratedLibrary.resolve("settings.gradle.kts")
        settings.writeText(settings.readText() + """

            project(":bindings:jni").apply { projectDir = file("bindings/jni"); name = "TestLib-jni" }
            project(":bindings:web").apply { projectDir = file("bindings/web"); name = "browser" }
        """.trimIndent())
        val builder = project(":examples:TestLib:lib:builder").buildFile.readText()
        migratedLibrary.resolve("builder/build.gradle.kts").writeText(builder + """

            jParser {
                moduleName.set("TestLib")
                moduleJNISuffix.set("bindings/TestLib-jni")
                moduleWebSuffix.set("bindings/browser")
            }
        """.trimIndent())
    }
}
val verifyTestLibLayout = externalTask(project, "verifyTestLibModuleLayout", migratedLibrary, ":bindings:TestLib-jni:jar", migratedInputs)
verifyTestLibLayout.configure {
    args(":bindings:ffm:jar", ":bindings:browser:wasmJar")
    doLast {
        check(migratedLibrary.resolve("bindings/web/build/emscripten/web_wasm/lib/testlib.wasm").isFile)
        for ((module, adapter) in mapOf("bindings/jni" to "Jni", "bindings/ffm" to "Ffm")) {
            val source = migratedLibrary.resolve("$module/src/main/java/demo/testlib/TestLib$adapter.java")
            check(source.isFile) { "Expected generated source in $source" }
            val compiled = migratedLibrary.resolve("$module/build/classes/java/main/demo/testlib/TestLib$adapter.class")
            check(compiled.isFile) { "Expected the TestLib adapter in $compiled" }
        }
    }
}

val verifyCleanBindings = externalTask(project, "verifyCleanGeneratedBindings", migratedLibrary, ":builder:clean", verifyTestLibLayout)
verifyCleanBindings.configure {
    val roots = listOf("core", "bindings/jni", "bindings/ffm", "bindings/web", "bindings/cpp").map {
        migratedLibrary.resolve("$it/src/main/java")
    }
    val handwritten = roots.first().resolve("demo/testlib/GameHelper.java")
    val contents = "package demo.testlib; class GameHelper {}\n"
    fun hasBindings(root: File) = root.walkTopDown().any {
        it.isFile && it.extension == "java" && it.useLines { lines -> lines.firstOrNull() == "// Generated by jParser for testlib." }
    }
    doFirst {
        check(roots.all(::hasBindings)) { "Expected generated sources in each Java module before clean" }
        handwritten.writeText(contents)
    }
    doLast {
        check(roots.none(::hasBindings)) { "Generated TestLib sources survived clean" }
        check(handwritten.readText() == contents) { "Clean changed a handwritten source" }
    }
}

val consumerTask = externalTask(project, "verifyPublishedGamePlugin", publishedGame, cppTask + "generateJNativeBindings",
    isolatedGame, ":examples:TestLib:lib:builder:publishApiPublicationToStagingRepository",
    ":examples:TestLib:lib:builder:publishRecipePublicationToStagingRepository")
consumerTask.configure {
    doLast {
        val adapter = publishedGame.resolve("platform/desktop/cpp/build/generated/jparser/jnative/java/demo/testlib/natives/TestLibNatives.java")
        check("@NativeImport" in adapter.readText()) { "Expected jNative imports in $adapter" }
    }
}

tasks.register("verifySnapshotConsumer") {
    group = "verification"
    dependsOn(sourceTask, sourceJni, consumerTask)
    doLast {
        val commits = mutableSetOf<String>()
        for (module in listOf("gen-idl", "gen-core", "gen-jni", "gen-ffm", "gen-web", "gen-jnative", "gen-build", "gen-build-tool", "api-core", "loader-core", "loader-web", "jvm", "gradle-plugin")) {
            val directory = toolsRepo.resolve("com/github/xpenatan/jParser/$module/$snapshot")
            val jar = directory.resolve("$module-$snapshot.jar")
            for (suffix in listOf("-sources.jar", "-javadoc.jar", ".module", ".pom")) {
                val artifact = directory.resolve("$module-$snapshot$suffix")
                check(artifact.isFile) { "Missing staged publication artifact: $artifact" }
            }
            JarFile(jar).use { binary ->
                val attrs = binary.manifest.mainAttributes
                val commit = requireNotNull(attrs.getValue("Build-Commit"))
                check(attrs.getValue("Implementation-Version") == snapshot)
                if (!providers.gradleProperty("jParserSnapshot").isPresent) check(snapshot == "${commit.take(7)}-SNAPSHOT")
                commits.add(commit)
                if (module == "gradle-plugin") {
                    for (id in pluginIds) {
                        val entry = checkNotNull(binary.getJarEntry("META-INF/gradle-plugins/$id.properties")) { "Missing plugin marker $id" }
                        val descriptor = Properties().apply { binary.getInputStream(entry).use(::load) }
                        val implementation = descriptor.getProperty("implementation-class").replace('.', '/') + ".class"
                        check(binary.getJarEntry(implementation) != null) { "Missing $implementation in $jar" }
                    }
                    val sources = jar.resolveSibling(jar.nameWithoutExtension + "-sources.jar")
                    val metadata = jar.resolveSibling(jar.nameWithoutExtension + ".module")
                    val variants = metadata.reader().use { JsonParser.parseReader(it).asJsonObject.getAsJsonArray("variants") }
                    val sourceVariant = variants.map { it.asJsonObject }.single {
                        it.getAsJsonObject("attributes").get("org.gradle.docstype")?.asString == "sources"
                    }
                    check(sourceVariant.getAsJsonArray("files").size() == 1) { "Expected one sources artifact in $metadata" }
                    JarFile(sources).use { archive ->
                        val entries = archive.entries().asSequence().toList()
                        for (id in pluginIds) {
                            val script = "$id.gradle.kts"
                            val entry = checkNotNull(entries.singleOrNull { file -> file.name.substringAfterLast('/') == script }) {
                                "Expected one source file for $id in $sources"
                            }
                            val original = checkout.resolve("gradle-plugin/src/main/kotlin/$script").readBytes()
                            check(archive.getInputStream(entry).use { input -> input.readBytes().contentEquals(original) }) {
                                "Published Kotlin DSL source differs from $script"
                            }
                        }
                        check(entries.none { file -> file.name.endsWith(".groovy") }) { "Unexpected Groovy source in $sources" }
                    }
                }
            }
        }
        check(commits.size == 1)
        for (id in pluginIds) {
            val directory = toolsRepo.resolve(id.replace('.', '/') + "/$id.gradle.plugin/$snapshot")
            check(directory.listFiles().orEmpty().any { it.extension == "pom" && "<version>$snapshot</version>" in it.readText() })
        }
    }
}

val modes = listOf("Static", "Shared")
for (mode in modes) {
    val task = cppTask + "runJNative$mode"
    externalTask(project, "verifyJNative${mode}FromSource", sourceGame, task, sourceInputs, sourceGameInputs)
    externalTask(project, "verifyIsolatedJNative$mode", publishedGame, task, isolatedGame, testlibSdk).configure {
        doLast {
            check(!publishedGame.resolve("../lib").exists())
            val build = publishedGame.resolve("platform/desktop/cpp/build")
            val dist = build.resolve("dist/jnative-" + mode.lowercase())
            val binary = dist.resolve(if (windows) "cpp.exe" else "cpp")
            check(imports(binary).contains(nativeName, ignoreCase = true) == (mode == "Shared"))
            check(dist.resolve(nativeName).isFile == (mode == "Shared"))
            check("@NativeImport" in build.resolve("generated/jparser/jnative/java/demo/testlib/natives/TestLibNatives.java").readText())
        }
    }
}

val binaryWork = qa.resolve("prebuilt")
val binaryRepo = binaryWork.resolve("repository")
val engineSdk = binaryWork.resolve("engine-sdk")
val engineBuild = fixtureBuild.resolve("prebuilt")
val configureEngine = tasks.register<Exec>("configurePrebuiltTestLibEngine") {
    val builder = project(":examples:TestLib:lib:builder")
    dependsOn(builder.path + ":generateBindings")
    commandLine("cmake", "-S", nativeTests.resolve("prebuilt"), "-B", engineBuild, "-DCMAKE_BUILD_TYPE=Release",
        "-DTESTLIB_SOURCES=" + builder.file("src/main/cpp/source/TestLib").invariantSeparatorsPath,
        "-DJPARSER_INCLUDE_DIR=" + builder.layout.buildDirectory.dir("generated/jparser/abi/include").get().asFile.invariantSeparatorsPath)
}
val compileEngine = tasks.register<Exec>("compilePrebuiltTestLibEngine") {
    dependsOn(configureEngine)
    commandLine("cmake", "--build", engineBuild, "--config", "Release")
}
val installEngine = tasks.register<Exec>("installPrebuiltTestLibEngine") {
    dependsOn(compileEngine)
    commandLine("cmake", "--install", engineBuild, "--config", "Release", "--prefix", engineSdk.invariantSeparatorsPath)
}
val binaryShared = binaryWork.resolve("shared")
val binaryStatic = binaryWork.resolve("static")
val binaryGame = binaryWork.resolve("game")
val sharedInputs = libraryWorkspace("preparePrebuiltSharedLibrary", binaryShared, packages = binaryRepo, prebuilt = "shared")
val staticInputs = libraryWorkspace("preparePrebuiltStaticLibrary", binaryStatic, packages = binaryRepo, prebuilt = "static")
val prebuiltInputs = tasks.register("preparePrebuiltTestLib") { dependsOn(installEngine, sharedInputs, staticInputs) }
val binaryConsumer = gameWorkspace("prepareBinaryConsumer", binaryGame, binaryRepo)
val stageJni = externalTask(project, "stagePrebuiltTestLibJni", binaryShared, ":builder:stageJni", prebuiltInputs)
val stageShared = externalTask(project, "stagePrebuiltTestLibSharedSdk", binaryShared, ":builder:stageNativeShared", stageJni)
val stageStatic = externalTask(project, "stagePrebuiltTestLibStaticSdk", binaryStatic, ":builder:stageNativeStatic", stageShared)
val binaryJvm = externalTask(project, "verifyPrebuiltTestLibJni", binaryGame, ":platform:desktop:jni:run", stageJni, binaryConsumer)
val binaryStaticGame = externalTask(project, "verifyPrebuiltTestLibStatic", binaryGame, cppTask + "runJNativeStatic", stageStatic, binaryConsumer)
val binarySharedGame = externalTask(project, "verifyPrebuiltTestLibShared", binaryGame, cppTask + "runJNativeShared", stageShared, binaryConsumer)
tasks.register("verifyPrebuiltInputs") { group = "verification"; dependsOn(binaryJvm, binaryStaticGame, binarySharedGame) }

val edit = qa.resolve("edit")
val editLibrary = edit.resolve("lib")
val editGame = edit.resolve("game")
val editLibraryInputs = libraryWorkspace("prepareSourceEditLibrary", editLibrary)
val editGameInputs = gameWorkspace("prepareSourceEditFixture", editGame, edit.resolve("empty-repository"), editLibrary)

tasks.register("verifyNativeOnlyEdit") {
    group = "verification"
    dependsOn(":prepareSnapshot", editLibraryInputs, editGameInputs)
    doLast {
        val source = editLibrary.resolve("builder/src/main/cpp/source/TestLib/src/MethodTest.cpp")
        val compiled = editGame.resolve("platform/desktop/cpp/build")
        val binary = compiled.resolve("dist/jnative-shared/$nativeName")
        val adapter = compiled.resolve("generated/jparser/jnative/java/demo/testlib/natives/TestLibNatives.java")
        fun build(log: String): String {
            val report = command(editGame, gradleCommand(cppTask + "runJNativeShared"))
            edit.resolve(log).writeText(report)
            return report
        }
        fun digest(file: File) = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).toList()
        fun adapterDigests(): List<List<Byte>> {
            val adapters = listOf("jni", "ffm", "web", "cpp")
            val tasks = adapters.map { ":bindings:$it:jar" }
            command(editLibrary, gradleCommand(tasks.first()) + tasks.drop(1))
            return adapters.map { backend ->
                digest(editLibrary.resolve("bindings/$backend/build/libs/testlib-$backend-0.1.0.jar"))
            }
        }
        val original = source.readText()
        build("before.log")
        val oldAdapterJars = adapterDigests()
        val oldBinary = digest(binary)
        val oldAdapter = digest(adapter)
        val extensions = editLibrary.resolve("builder/src/main/cpp/source/extensions")
        val extra = extensions.resolve("validation/nested/discovered.cc")
        val ignored = listOf(extensions.resolve("experimental/unlisted.cpp"),
            extensions.resolve("validation/benchmarks/ignored.cpp"))
        check((ignored + extra).none { it.exists() })
        try {
            for (file in ignored) {
                file.parentFile.mkdirs()
                file.writeText("#error Source filters must omit this file\n")
            }
            extra.parentFile.mkdirs()
            extra.writeText("bool rejectDelta(int delta) { return delta == -987654321; }\n")
            source.writeText("extern bool rejectDelta(int);\n" +
                original.replace("const auto next =", "if (rejectDelta(delta)) return 9;\n    const auto next ="))
            val log = build("after.log")
            val firstEdit = digest(binary)
            check(firstEdit != oldBinary && digest(adapter) == oldAdapter && adapterDigests() == oldAdapterJars)
            for (task in listOf(":generateBindings", ":generateJNativeBindings", ":platform:desktop:cpp:compileJava")) {
                check("$task UP-TO-DATE" in log) { "$task reran after a native-only edit; see $edit/after.log" }
            }
            extra.writeText("bool rejectDelta(int delta) { return delta == -987654320; }\n")
            build("extra-root-edit.log")
            check(digest(binary) != firstEdit && digest(adapter) == oldAdapter)
        } finally {
            source.writeText(original)
            for (file in ignored + extra) Files.deleteIfExists(file.toPath())
        }
        val base = editLibrary.resolve("base/src/main/java/demo/testlib/MethodTest.java")
        base.parentFile.mkdirs()
        try {
            base.writeText("""
                package demo.testlib;
                class MethodTest {
                    /*[-CPP;-NATIVE]
                        return reinterpret_cast<MethodTest*>(self)->add(static_cast<int32_t>(delta));
                    */
                    public native void add(int delta);
                }
            """.trimIndent())
            build("binding-edit.log")
            val facade = editLibrary.resolve("builder/build/generated/jparser/abi/src/testlib.cpp")
            check(digest(adapter) == oldAdapter && "static_cast<int32_t>(delta)" in facade.readText())
            check(digest(binary) != oldBinary)
        } finally {
            base.delete()
        }
    }
}

val sharedGameInputs = gameWorkspace("prepareNativeSharedLibGame", sharedNativeGame, platforms = listOf("desktop/cpp"), sample = "shared")
for (mode in modes) {
    val archives = listOf("libA", "libB", "libC", "libD").flatMap { library ->
        val builder = ":examples:SharedLib:$library:builder"
        if (mode == "Shared" || library == "libD") listOf("$builder:stageCpp", "$builder:stageNativeShared")
        else listOf("$builder:stageCpp")
    }
    externalTask(project, "verifySharedLibJNative$mode", sharedNativeGame, cppTask + "runJNative$mode", sharedGameInputs, archives)
}
val allStaticGame = qa.resolve("cpp-classifiers")
val allStaticInputs = gameWorkspace("prepareAllStaticGame", allStaticGame, platforms = listOf("desktop/cpp"), sample = "shared")
val cppPublications = listOf("libA", "libB", "libC", "libD").map { ":examples:SharedLib:$it:builder:stageCpp" }
val mixedClassifiers = externalTask(project, "verifyPublishedCppMixedClassifiers", allStaticGame, cppTask + "runJNativeStatic",
    allStaticInputs, cppPublications, ":examples:SharedLib:libD:builder:stageNativeShared")
mixedClassifiers.configure {
    doLast {
        val dist = allStaticGame.resolve("platform/desktop/cpp/build/dist/jnative-static")
        check(dist.resolve(System.mapLibraryName("label")).isFile)
    }
}
externalTask(project, "verifyPublishedCppStaticClassifiers", allStaticGame, cppTask + "runJNativeStatic", mixedClassifiers).configure {
    args("-PallStatic")
    doLast {
        val distribution = allStaticGame.resolve("platform/desktop/cpp/build/dist/jnative-static")
        val executable = distribution.resolve(if (windows) "cpp.exe" else "cpp")
        val imports = imports(executable)
        for (library in listOf("corelib", "writer", "reader", "label")) {
            check(!imports.contains(System.mapLibraryName(library), ignoreCase = true))
            check(!distribution.resolve(System.mapLibraryName(library)).exists())
        }
    }
}
tasks.named("verifyPublishedNativePackaging") { dependsOn("verifyPublishedCppStaticClassifiers", localCpp) }

tasks.register("verifyDesktopCppIntegration") {
    group = "verification"
    dependsOn("verifyIsolatedJNativeStatic", "verifyIsolatedJNativeShared",
        "verifyJNativeStaticFromSource", "verifyJNativeSharedFromSource")
}
tasks.register("verifyConsumerPackaging") {
    group = "verification"
    dependsOn(publishedJni, publishedFfm, publishedJs, publishedWasm)
    dependsOn("verifyIsolatedJNativeStatic", "verifyIsolatedJNativeShared", verifyCleanBindings, verifyCustomLayout, "verifyNativeC",
        ":examples:TestLib:app:platform:desktop:ffm:verifyDistributionFailures", "verifyNativeOnlyEdit", "verifyPrebuiltInputs")
}

tasks.register("verifyWebIdl") {
    group = "verification"
    description = "Compiles each example's upstream Binder glue and runs TestLib directly from JavaScript."
    val builder = project(":examples:TestLib:lib:builder")
    dependsOn(builder.path + ":buildNativeWebStatic")
    for (library in listOf("libA", "libB", "libC", "libD")) {
        dependsOn(":examples:SharedLib:$library:builder:buildNativeWeb")
    }
    doLast {
        val work = fixtureBuild.resolve("webidl").apply { mkdirs() }
        val probe = nativeTests.resolve("webidl")
        val artifacts = builder.layout.buildDirectory.get().asFile
        val environment = EmscriptenToolchain.environmentForBuild()
        val emsdk = File(System.getenv("EMSDK"))
        val configure = listOf("cmake", "-S", probe.absolutePath, "-B", work.absolutePath,
            "-G", EmscriptenToolchain.generator(if (windows) "windows" else "unix"),
            "-DCMAKE_TOOLCHAIN_FILE=" + emsdk.resolve("upstream/emscripten/cmake/Modules/Platform/Emscripten.cmake").invariantSeparatorsPath,
            "-DGENERATED=" + artifacts.resolve("generated/jparser").invariantSeparatorsPath,
            "-DGLUE=" + artifacts.resolve("tmp/native/web_static/objects/webidl").invariantSeparatorsPath,
            "-DSDK=" + artifacts.resolve("jParser/web_static").invariantSeparatorsPath)
        command(work, configure, environment)
        command(work, listOf("cmake", "--build", work.absolutePath), environment)
        val node = System.getenv("EMSDK_NODE") ?: "node"
        logger.lifecycle(command(work, listOf(node, probe.resolve("check.cjs").absolutePath, work.resolve("binder-smoke.js").absolutePath)))
    }
}

val stagingRepository = providers.environmentVariable("TESTLIB_REPOSITORY").orElse(exampleRepo.absolutePath)
// In the checkout the examples consume the same coordinates as a standalone game, built from local sources.
val exampleModules = project(":examples").subprojects.filter { it.childProjects.isEmpty() }
configure(exampleModules) {
    group = path.removePrefix(":").replace(':', '.')
    version = "0.1.0"
    pluginManager.withPlugin("base") {
        val moduleClean = tasks.named("clean")
        rootProject.tasks.named("clean") { dependsOn(moduleClean) }
    }
    pluginManager.withPlugin("com.github.xpenatan.jParser") {
        extensions.configure<PublishingExtension> {
            repositories.maven {
                name = "staging"
                url = uri(stagingRepository.get())
            }
        }
    }
}

val libraries = exampleModules.filter { it.name == "builder" }.map { evaluationDependsOn(it.path) }.flatMap { builder ->
    val binding = builder.extensions.getByType<JParserExtension>()
    val core = binding.libraryModule(binding.moduleCoreSuffix.get())
    builder.extensions.getByType<PublishingExtension>().publications.withType<MavenPublication>().map {
        val backend = com.github.xpenatan.jparser.builder.tool.LibraryBackend.values().find { backend -> backend.directory == it.name }
        it to when {
            backend != null -> binding.adapterModule(backend).path
            it.name == "api" -> core.path
            else -> builder.path
        }
    }
}
configure(exampleModules) {
    configurations.configureEach {
        resolutionStrategy.dependencySubstitution {
            substitute(module("com.github.xpenatan.jParser:gen-build-tool:${rootProject.version}"))
                .using(project(":jParser:gen:gen-build-tool"))
            substitute(module("com.github.xpenatan.jParser:jvm:${rootProject.version}"))
                .using(project(":jParser:runtime:core"))
            substitute(module("com.github.xpenatan.jParser:loader-core:${rootProject.version}"))
                .using(project(":jParser:loader:loader-core"))
            substitute(module("com.github.xpenatan.jParser:loader-web:${rootProject.version}"))
                .using(project(":jParser:loader:loader-web"))
            for ((publication, path) in libraries) {
                val coordinate = "${publication.groupId}:${publication.artifactId}"
                val owner = project(path)
                val target = if (!path.endsWith(":builder")) owner else variant(owner) {
                    capabilities { requireCapability(coordinate) }
                }
                substitute(module("$coordinate:${publication.version}")).using(target)
            }
        }
    }
}
