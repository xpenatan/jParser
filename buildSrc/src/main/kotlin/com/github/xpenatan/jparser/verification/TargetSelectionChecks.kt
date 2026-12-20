package com.github.xpenatan.jparser.verification

import com.github.xpenatan.jparser.builder.LibraryTask

import com.github.xpenatan.jparser.builder.Builder
import com.github.xpenatan.jparser.builder.LibraryBindings
import com.github.xpenatan.jparser.builder.tool.LibraryBackend
import org.gradle.api.Project
import java.util.jar.JarFile

/** Exercise the installed plugin in an ordinary consumer, using only the requested binding leaves. */
internal fun Project.registerTargetSelectionChecks(builds: VerificationBuilds): Unit = with(builds) {
    val directory = qa.resolve("targets/lib")
    val packages = qa.resolve("targets/repository")
    val prepare = libraryWorkspace("prepareTargetSelection", directory, "manual", packages)
    val shared = exampleProject("manual").file("lib/builder/build.gradle.kts").readText().substringBefore("    jni(")
    tasks.register("verifyTargetSelection") {
        group = "verification"
        dependsOn(":prepareSnapshot", prepare)
        doLast {
            val arch = Builder.hostPlatform().substringAfter("-")
            val os = if (windows) "windows" else if (mac) "macos" else "linux"
            val jni = LibraryTask.desktopName("jni", "release")
            val modules = mutableListOf(":base", ":builder", ":core")
            val generated = directory.resolve("builder/build/generated/jparser")
            val bindings = directory.resolve("bindings")
            val handwritten = bindings.resolve("jni/src/main/java/demo/manual/User.java")
            val adapters = listOf("jni", "ffm", "cpp", "web")
            fun verify(name: String, backend: String, scope: String, build: String) {
                val module = ":bindings:$backend"
                if (module !in modules) modules.add(module)
                val settings = externalSettings("targets", modules, packages, sample = "manual")
                directory.resolve("settings.gradle.kts").writeText(settings)
                directory.resolve("builder/build.gradle.kts").writeText(shared + "    $scope\n}\n")
                val report = command(directory, gradleCommand(":builder:$build") +
                    listOf(":builder:${backend}_sources_jar", ":builder:tasks", "--all", "--console=plain"))
                directory.parentFile.resolve("$name.log").writeText(report)
                check(directory.resolve("core/src/main/java/demo/manual/MathLibrary.java").isFile)
                val bindingJar = bindings.resolve("$backend/build/libs/manual-$backend-0.1.0.jar")
                JarFile(bindingJar).use { check(it.getEntry("demo/manual/MathLibrary.class") != null) }
                val sources = directory.resolve("builder/build/libs/manual-$backend-0.1.0-sources.jar")
                val selected = LibraryBackend.values().single { it.directory == backend }
                LibraryBindings.verify(generated, listOf(sources), mapOf(selected to bindings.resolve("$backend/src/main/java")))
                check(report.lineSequence().none { it.startsWith("shared_") || ":builder:shared_" in it })
                check(report.contains("> Task :builder:$build"))
                check(!report.contains("> Task :builder:publish"))
                val availableBuilds = report.lineSequence().filter { " - Generates and compiles the " in it }
                    .map { it.substringBefore(" - ") }.toSet()
                check("without compiling." !in report)
                val expected = setOf(build)
                check(availableBuilds == expected) { "$name registered $availableBuilds instead of $expected" }
                for (adapter in adapters) {
                    val enabled = adapter == backend
                    check(generated.resolve(adapter).isDirectory == enabled) { "$name generated the wrong adapters for $adapter" }
                    check(bindings.resolve("$adapter/src/main/java/demo/manual/MathLibrary.java").isFile == enabled)
                    val title = adapter.replaceFirstChar(Char::uppercaseChar)
                    check(report.contains("> Task :bindings:$adapter:compileJava") == enabled) {
                        "$name compiled the wrong bindings for $adapter"
                    }
                    check(report.contains("publish${title}PublicationToStagingRepository") == enabled) {
                        "$name configured incorrect publications for $adapter"
                    }
                }
                check(!report.contains("web_compile_js"))
                if (backend == "jni" || backend == "ffm") {
                    check(report.contains("> Task :builder:${backend}_release_compile_shared"))
                    val platform = Builder.hostPlatform()
                    val archive = bindings.resolve("$backend/build/libs/manual-$backend-0.1.0-$platform.jar")
                    JarFile(archive).use { check(it.getEntry(System.mapLibraryName("manual")) != null) }
                }
                if (backend == "web") {
                    check(generated.resolve("web/loaders/wasm/manual.loader.js").isFile)
                    check(!generated.resolve("web/loaders/js").exists())
                    check(!bindings.resolve("web/build/libs/manual-web-0.1.0-js.jar").exists())
                    val archive = bindings.resolve("web/build/libs/manual-web-0.1.0-wasm.jar")
                    JarFile(archive).use { jar ->
                        check(jar.manifest.mainAttributes.getValue("JParser-Classifier") == "manual-web:wasm")
                        check(jar.getEntry("manual.wasm") != null && jar.getEntry("manual.js") != null)
                    }
                } else {
                    check(!report.contains("web_release_compile_wasm -"))
                }
                if (backend != "cpp") check(!report.contains("cpp_release_static_web_compile"))
                logger.lifecycle("ManualLib selective build $name pass")
            }

            // The first build does not even register another binding module.
            verify("only-jni", "jni", "jni(\"release\") { primaryArtifact(); cmake(\"-DBUILD_SHARED_LIBS=ON\"); $os { architectures(\"$arch\") } }", jni)
            val implicit = directory.resolve("builder/build/jParser/jni-shared/sdk.properties")
                .readLines().single { it.startsWith("configuration=") }.substringAfter('=')
            val project = directory.resolve("builder/build/cmake/jni-shared/CMakeLists.txt").readText()
            check("set(CMAKE_BUILD_TYPE " !in project)
            check(Builder.DEFAULT_CMAKE_HEADER in project)
            check("set(CMAKE_CXX_STANDARD [=[${Builder.DEFAULT_CXX_STANDARD}]=]" in project)
            handwritten.writeText("package demo.manual; class User {}\n")
            verify("only-ffm", "ffm", "ffm(\"release\") { primaryArtifact(); cmake(\"-DBUILD_SHARED_LIBS=ON\"); $os { architectures(\"$arch\") } }", LibraryTask.desktopName("ffm", "release"))
            check(handwritten.readText().contains("class User"))
            check(bindings.resolve("jni/build/libs").listFiles().orEmpty().none { it.name.startsWith("manual-jni-0.1.0-$os-") })
            verify("only-web", "web", "web(\"release\") { primaryArtifact(); cmake(*emscripten); cmake(\"-G\", webGenerator); linkerFlags(\"--no-entry\", \"-sMODULARIZE=1\", \"-sEXPORTED_FUNCTIONS=@JP_WEB_EXPORTS@\") }", "web_wasm_release")
            verify("only-cpp-web", "cpp", "cpp(\"release_static\") { primaryArtifact(); cmake(\"-DBUILD_SHARED_LIBS=OFF\"); web { cmake(*emscripten); cmake(\"-G\", webGenerator) } }", "cpp_web_release_static")
            val cpp = bindings.resolve("cpp/build/libs/manual-cpp-0.1.0-web-static.jar")
            JarFile(cpp).use { jar ->
                for (entry in listOf("lib/libmanual.a", "link-options.txt", "include/math/math.h", "META-INF/jparser/recipes/manual.json"))
                    check(jar.getEntry(entry) != null) { "$cpp is missing $entry" }
            }
            check(bindings.resolve("web/build/libs").listFiles().orEmpty().none {
                it.name == "manual-web-0.1.0-js.jar" || it.name == "manual-web-0.1.0-wasm.jar"
            })

            // The task name alone never chooses a CMake configuration.
            val script = directory.resolve("builder/build.gradle.kts")
            val options = """cmake("-DCMAKE_BUILD_TYPE=Debug", "-DJPAR_TEST_TOGGLE=ON")"""
            val prefix = jni.removeSuffix("_release")
            val blocks = shared + """
                jni("debug") {
                    cmake("-DBUILD_SHARED_LIBS=ON")
                    generateTask(true)
                    $os {
                        architectures("$arch")
                        cmake("-U", "CMAKE_CXX_STANDARD")
                    }
                }
                jni("release") {
                    cmake("-DBUILD_SHARED_LIBS=ON")
                    $options
                    $os {
                        architectures("$arch")
                        cmake("-DCMAKE_CXX_STANDARD=20")
                        cppFlags("-DNAMED_BLOCK=1")
                    }
                }
                jni("fastMath") {
                    cmake("-DBUILD_SHARED_LIBS=ON")
                    $os {
                        architectures("$arch")
                        clearCmake()
                        cmake("-DBUILD_SHARED_LIBS=ON", "-DCMAKE_BUILD_TYPE=Release")
                    }
                }
            }
            """.trimIndent()
            script.writeText(blocks)
            val install = directory.resolve("builder/build/jParser/jni_debug")
            fun installedFiles() = install.walkTopDown().associate { it.path to it.lastModified() }
            val beforeExport = installedFiles()
            val export = command(directory, gradleCommand(":builder:${prefix}_debug_generate") +
                listOf(":builder:tasks", "--console=plain"))
            check(directory.resolve("builder/build/cmake/jni_debug/shared/CMakePresets.json").isFile)
            check(beforeExport == installedFiles()) { "Generation changed the existing JNI installation" }
            check(export.lineSequence().filter { it.startsWith("> Task ") }.none {
                "_compile_" in it || "compileJava" in it || "_jar" in it || "_prune_" in it
            })
            check("${prefix}_debug_generate - " in export && "${prefix}_release_generate" !in export)
            val named = command(directory, gradleCommand(":builder:${prefix}_debug") +
                listOf(":builder:${prefix}_release", ":builder:${prefix}_fast_math", ":builder:jni_stage", "--console=plain"))
            directory.parentFile.resolve("named-jni.log").writeText(named)
            check(named.lineSequence().count { it.startsWith("> Task :builder:api_generate_sources") } == 1)
            check(named.lineSequence().count { it.startsWith("> Task :bindings:jni:compileJava") } == 1)
            for ((name, config) in mapOf("debug" to implicit, "release" to "Debug", "fast_math" to "Release")) {
                val root = directory.resolve("builder/build")
                val cmake = root.resolve("cmake/jni_${name}/shared/CMakeLists.txt").readText()
                check(("NAMED_BLOCK=1" in cmake) == (name == "release"))
                check(("set(CMAKE_CXX_STANDARD " in cmake) == (name == "release"))
                if (name == "release") check("set(CMAKE_CXX_STANDARD [=[20]=]" in cmake)
                check(("set(CMAKE_POSITION_INDEPENDENT_CODE " in cmake) == (name != "fast_math"))
                check("/DEBUG:" !in cmake && "dsymutil" !in cmake && "--strip-debug" !in cmake)
                val sdk = root.resolve("jParser/jni_${name}/shared/sdk.properties")
                check("configuration=$config" in sdk.readLines()) { "Unexpected CMake configuration for $name" }
                val classifier = "${Builder.hostPlatform()}-$name"
                val archive = bindings.resolve("jni/build/libs/manual-jni-0.1.0-$classifier.jar")
                check(packages.resolve("example/manual/manual-jni/0.1.0/${archive.name}").isFile)
                JarFile(archive).use { jar ->
                    check(jar.getEntry(System.mapLibraryName("manual")) != null)
                    check(jar.manifest.mainAttributes.getValue("JParser-Classifier") == "manual-jni:$classifier")
                }
            }
            // Removed CMake definitions must not persist in an existing build.
            val cache = directory.resolve("builder/build/tmp/native/jni_release/shared/objects/CMakeCache.txt")
            check("JPAR_TEST_TOGGLE:" in cache.readText())
            script.writeText(blocks.replace(options, ""))
            val rebuilt = command(directory, gradleCommand(":builder:${prefix}_release") + "--console=plain")
            check("JPAR_TEST_TOGGLE:" !in cache.readText())
            check("configuration=$implicit" in directory.resolve("builder/build/jParser/jni_release/shared/sdk.properties").readLines())
            check(":builder:jni_debug_compile_shared" !in rebuilt && ":builder:jni_fast_math_compile_shared" !in rebuilt)
            logger.lifecycle("ManualLib independent named JNI builds pass")

            val sdk = Builder.library(directory.resolve("builder"), "manual", "demo.manual", "math/math.h")
                .cpp("invalid") { it.web {} }
            val invalid = runCatching { sdk.plan() }.exceptionOrNull()
            check(invalid is IllegalArgumentException && "BUILD_SHARED_LIBS" in invalid.message.orEmpty())
            directory.resolve("builder/build.gradle.kts").writeText(shared + "    cpp(\"invalid\") { web {} }\n}\n")
            val error = runCatching { command(directory, gradleCommand(":builder:tasks")) }.exceptionOrNull()
            check(error is IllegalStateException && invalid.message!! in error.message.orEmpty()) {
                "Gradle did not report the SDK error '${invalid.message}'. Received $error"
            }
            logger.lifecycle("Invalid cpp.web selection reported the same error through Gradle and Java")
        }
    }
}
