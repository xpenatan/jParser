package com.github.xpenatan.jparser.verification

import com.github.xpenatan.jparser.builder.LibraryTask

import com.github.xpenatan.jparser.builder.Builder
import com.github.xpenatan.jparser.builder.tool.LibraryBackend
import com.github.xpenatan.jparser.gradle.bindingTarget
import com.github.xpenatan.jparser.gradle.bindingsOnly
import com.github.xpenatan.jparser.generator.BindingVerifier
import com.github.xpenatan.jparser.model.RecipeIO
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URLClassLoader
import java.nio.file.Files
import java.util.Properties
import java.util.jar.JarFile
import org.gradle.api.Project
import org.gradle.api.attributes.LibraryElements
import org.gradle.api.attributes.Usage
import org.gradle.api.plugins.JavaApplication
import org.gradle.api.tasks.Exec
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.bundling.Jar
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.named
import org.gradle.kotlin.dsl.register

internal fun Project.registerLauncherChecks(builds: VerificationBuilds): Unit = with(builds) {
    tasks.register("verifyCombinedBinaryContents") {
        group = "verification"
        val platforms = project(":examples:SharedLib:app:platform")
        val launchers = listOf("desktop:jni", "desktop:ffm").map { platforms.project(it) }
        val payloads = launchers.map { tasks.named("combineSharedLib${it.name.uppercase()}") }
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

    val cBuild = verificationBuild.resolve("abi")
    val sdk = checkout.resolve("examples/TestLib/lib/builder/build/jParser/static")
    val configureC = tasks.register<Exec>("configureNativeCCheck") {
        dependsOn(":examples:TestLib:lib:builder:${LibraryTask.desktopName("cpp", "release_static")}")
        commandLine("cmake", "-S", builds.inputs.resolve("abi"), "-B", cBuild, "-DCMAKE_BUILD_TYPE=Release", "-DSDK=" + sdk.invariantSeparatorsPath)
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

    val jniVariant = providers.gradleProperty("jniVariant").orNull
    for (sample in project(":examples").childProjects.values) {
        val platform = sample.project("app:platform")
        fun bindingClasses(launcher: Project) = launcher.configurations.getByName("runtimeClasspath").incoming.artifactView {
            withVariantReselection()
            attributes {
                attribute(bindingTarget, bindingsOnly)
                attribute(Usage.USAGE_ATTRIBUTE, launcher.objects.named(Usage::class.java, Usage.JAVA_RUNTIME))
                attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, launcher.objects.named(LibraryElements::class.java, LibraryElements.JAR))
            }
        }.files
        val producers = sample.subprojects.filter { it.name == "builder" }
        fun consoleCheck(launcher: Project, taskName: String, run: String) {
            launcher.tasks.register<JavaExec>(taskName) {
                group = "verification"
                val app = launcher.tasks.named<JavaExec>("run").get()
                if (run == "run") {
                    val name = LibraryTask.desktopName(launcher.name, if (launcher.name == "jni") jniVariant ?: "release" else "release")
                    dependsOn(producers.map { "${it.path}:$name" })
                    classpath = app.classpath
                } else {
                    val main = launcher.extensions.getByType<SourceSetContainer>().getByName("main")
                    val combined = project(":gradle-plugin").tasks.named("combine${sample.name}${launcher.name.uppercase()}")
                    classpath = main.output + bindingClasses(launcher) + launcher.files(combined)
                }
                mainClass.set(app.mainClass)
                val console = ByteArrayOutputStream()
                standardOutput = console
                doLast {
                    val result = console.toString(Charsets.UTF_8).trim()
                    check(result == "pass") { "Expected pass from ${app.mainClass.get()}, got: $result" }
                    logger.lifecycle("${sample.name} ${launcher.path.substringAfter(":platform:")} $run $result")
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
            // Combined linking is a separate SDK integration test, never part of the application's run task.
            val kind = LibraryBackend.valueOf(launcher.name.uppercase())
            tasks.register("combine${sample.name}$kind") {
                val runtime = bindingClasses(launcher)
                val archives = files(producers.map { it.tasks.named("cpp_release_static_package_sdk") })
                val recipes = files(producers.map { it.tasks.named("recipe_jar") })
                val output = verificationBuild.resolve("combined/${sample.name}/$kind/game_native-runtime.jar")
                inputs.files(runtime, recipes, archives)
                outputs.file(output)
                doLast {
                    val game = Builder.game(runtime.files)
                    val host = com.github.xpenatan.jparser.builder.Builder.hostPlatform()
                    val windowsHost = host.startsWith("windows-")
                    val settings = mutableMapOf("BUILD_SHARED_LIBS" to "ON", "CMAKE_BUILD_TYPE" to "Release")
                    if (windowsHost) settings["CMAKE_MSVC_RUNTIME_LIBRARY"] = "MultiThreadedDLL"
                    val link = com.github.xpenatan.jparser.builder.game.GameBuilder.CombinedOptions(
                        "cmake_minimum_required(VERSION 3.24)\nproject(jparser_combined LANGUAGES C CXX)", settings,
                        "$<LINK_LIBRARY:WHOLE_ARCHIVE,@LIBRARY@>",
                        when {
                            windowsHost -> ""
                            host.startsWith("macos-") -> "LINKER:-u,_@SYMBOL@"
                            else -> "LINKER:--undefined=@SYMBOL@"
                        }, windowsHost)
                    val cmake = game.generateCombinedCMake("game_native", kind, recipes.files, archives.files, temporaryDir.resolve("cmake"), link)
                    game.buildCombinedNatives(cmake, temporaryDir.resolve("objects"), output)
                }
            }
            consoleCheck(launcher, "checkGame", "run")
            consoleCheck(launcher, "checkCombinedGame", "runCombined")
        }
        if (jniVariant != null) {
            platform.project("desktop:jni").tasks.named<JavaExec>("checkGame") {
                doFirst {
                    val runtime = classpath.files
                    for (builder in sample.subprojects.filter { it.name == "builder" }) {
                        val jarTask = if (jniVariant == "release") "jni_desktop_jar" else "jni_${jniVariant}_desktop_jar"
                        val binding = builder.parent!!.project("bindings:jni")
                        val jar = binding.tasks.named<Jar>(jarTask).get().archiveFile.get().asFile
                        val name = binding.tasks.named<Jar>("jni_desktop_jar").get().archiveFileName.get()
                        val local = binding.layout.buildDirectory.file("libs/$name").get().asFile
                        check(local in runtime && Files.mismatch(local.toPath(), jar.toPath()) == -1L) {
                            "${sample.name} should run with ${jar.name} installed as $name"
                        }
                        val folder = if (jniVariant == "release") "jni-shared" else "jni_$jniVariant/shared"
                        val sdk = builder.layout.buildDirectory.file("jParser/$folder/sdk.properties").get().asFile
                        val configuration = Properties().apply { sdk.inputStream().use(::load) }.getProperty("configuration")
                        // These expectations match the explicit cmake() calls in the example builders.
                        val expected = mapOf("debug" to "Debug", "release" to "Release")[jniVariant]
                        check(expected == null || configuration == expected) {
                            "${jar.name} expected CMake $expected, found $configuration"
                        }
                        logger.lifecycle("${sample.name} JNI ${jar.name} CMake $configuration")
                    }
                }
            }
        }
        fun nativeConsoleCheck(launcher: Project, mode: String, label: String) {
            launcher.tasks.withType(Exec::class.java).matching { it.name == "runJNative$mode" }.configureEach {
                val console = ByteArrayOutputStream()
                standardOutput = console
                doLast {
                    val result = console.toString(Charsets.UTF_8).trim()
                    logger.lifecycle("$label $result")
                    check(result.lines().count { it.trim() == "pass" } == 1 && result.lines().none { it.trim() == "fail" }) {
                        "$label did not report a single successful run"
                    }
                }
            }
        }
        for (mode in listOf("Static", "Shared")) {
            nativeConsoleCheck(platform.project("desktop:cpp"), mode, "${sample.name} desktop:cpp $mode")
        }
        val abi = providers.gradleProperty("androidAbi").getOrElse("x86_64")
        val ios = providers.gradleProperty("iosTarget").getOrElse("ios-simulator-arm64")
        nativeConsoleCheck(platform.project("android:cpp"), "Static", "${sample.name.lowercase()} android-$abi cpp")
        nativeConsoleCheck(platform.project("ios:cpp"), "Static", "${sample.name.lowercase()} $ios cpp")
        for (target in listOf("js", "wasm", "cpp")) {
            val web = platform.project("web:$target")
            browserCheck(web, "checkGame", "assembleWeb", target, web.layout.buildDirectory.dir("dist/run").get().asFile)
            if (sample.name == "SharedLib" && target != "cpp") {
                browserCheck(web, "checkSharedGame", "assembleSharedWeb", target, web.layout.buildDirectory.dir("dist/shared").get().asFile)
            }
        }
    }

    tasks.named("verifyExamples") {
        doLast {
            for (sample in project(":examples").childProjects.values) {
                val builder = "Build${sample.name}App"
                val core = sample.project("app:core")
                check(core.fileTree("src/main/java") { include("**/$builder.java") }.isEmpty) {
                    "$builder belongs in the C++ platform launchers"
                }
                for (target in listOf("desktop", "android", "ios", "web")) {
                    val cpp = sample.project("app:platform:$target:cpp")
                    val program = cpp.fileTree("src/main/java") { include("**/$builder.java") }.singleFile
                    val compile = cpp.tasks.named<JavaCompile>("compileJava").get()
                    check(program !in compile.source) { "${cpp.path} must exclude $program from game compilation" }
                }
                val sources = sample.file("app/core/src/main/resources")
                val (jsLibraries, wasmLibraries) = listOf("js", "wasm").map { target ->
                    val web = sample.project("app:platform:web:$target")
                    val distribution = web.layout.buildDirectory.dir("dist/run").get().asFile
                    for (name in listOf("index.html", "main.js")) {
                        check(!web.file("src/main/resources/$name").exists() &&
                                distribution.resolve(name).readText().let { text ->
                                    val source = sources.resolve(name).readText().replace("\${app}", target)
                                    if (sample.name == "SharedLib" && name == "main.js") text.endsWith(source) else text == source
                                }) {
                            "Expected ${web.path} to use the shared $name from $sources"
                        }
                    }
                    val entry = "main.js"
                    check(distribution.resolve(entry).isFile && entry in distribution.resolve("index.html").readText()) {
                        "Expected ${web.path} to launch $entry in $distribution"
                    }
                    check(distribution.resolve("application.$target").isFile)
                    distribution.listFiles().orEmpty().filter { it.extension == "wasm" && it.name != "application.wasm" }
                        .associateBy { it.name }
                }
                check(jsLibraries.isNotEmpty() && jsLibraries.keys == wasmLibraries.keys) {
                    "${sample.name} must ship the same native Wasm libraries in both TeaVM apps"
                }
                for ((name, library) in jsLibraries) {
                    check(Files.mismatch(library.toPath(), wasmLibraries.getValue(name).toPath()) == -1L) {
                        "${sample.name} shipped different copies of $name in its TeaVM apps"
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
            dependsOn(game.tasks.named("checkGame"))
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
                        // A long-lived Gradle daemon can retain an earlier build of the same binding JAR.
                        val connection = marker.openConnection().apply { useCaches = false }
                        Properties().apply { connection.getInputStream().use(::load) }.getProperty("abi")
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
        dependsOn(testlibFfm.tasks.named("checkGame"))
        val separate = testlibFfm.tasks.named<JavaExec>("run").get()
        val combined = testlibFfm.tasks.named<JavaExec>("checkCombinedGame").get()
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
            sync { from(generated); into(changed) }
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
            dependsOn(":examples:SharedLib:$module:builder:${LibraryTask.desktopName("cpp", "release_static")}")
            dependsOn(":examples:SharedLib:$module:builder:${LibraryTask.desktopName("cpp", "release_shared")}")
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
            val maps = fileTree(sharedNativeGame.resolve("platform/desktop/cpp/build/static")) {
                include("**/shared-game.map", "**/cpp.map")
            }
            val getter = Regex("""(?:0x[0-9a-fA-F]+|[0-9a-fA-F]+:[0-9a-fA-F]+)\s+(?:[^\s]+\s+)*?_?jp_corelib_v1_get(?:\s|$)""")
            check(maps.any { it.readLines().count(getter::containsMatchIn) == 1 }) { "Expected one core getter in $maps" }
        }
    }

    tasks.register("verifyWebIdl") {
        group = "verification"
        description = "Compiles each example's upstream Binder glue and runs TestLib directly from JavaScript."
        val builder = project(":examples:TestLib:lib:builder")
        dependsOn(builder.path + ":cpp_web_release_static")
        for (library in listOf("libA", "libB", "libC", "libD")) {
            dependsOn(":examples:SharedLib:$library:builder:web_wasm_release")
        }
        doLast {
            val work = verificationBuild.resolve("webidl").apply { mkdirs() }
            val probe = builds.inputs.resolve("webidl")
            val artifacts = builder.layout.buildDirectory.get().asFile
            val emsdk = File(System.getenv("EMSDK"))
            val configure = listOf("cmake", "-S", probe.absolutePath, "-B", work.absolutePath,
                "-G", if (windows) "MinGW Makefiles" else "Unix Makefiles",
                "-DCMAKE_TOOLCHAIN_FILE=" + emsdk.resolve("upstream/emscripten/cmake/Modules/Platform/Emscripten.cmake").invariantSeparatorsPath,
                "-DGENERATED=" + artifacts.resolve("generated/jparser").invariantSeparatorsPath,
                "-DGLUE=" + artifacts.resolve("tmp/native/web_static/objects/webidl").invariantSeparatorsPath,
                "-DSDK=" + artifacts.resolve("jParser/web_static").invariantSeparatorsPath)
            command(work, configure)
            command(work, listOf("cmake", "--build", work.absolutePath))
            val node = System.getenv("EMSDK_NODE") ?: "node"
            logger.lifecycle(command(work, listOf(node, probe.resolve("check.cjs").absolutePath, work.resolve("binder-smoke.js").absolutePath)))
        }
    }
}
