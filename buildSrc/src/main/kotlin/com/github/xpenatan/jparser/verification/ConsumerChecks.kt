package com.github.xpenatan.jparser.verification

import com.github.xpenatan.jparser.builder.LibraryTask
import com.github.xpenatan.jparser.builder.ModuleJavaSources

import com.google.gson.JsonParser
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Properties
import java.util.jar.JarEntry
import java.util.jar.JarFile
import java.util.jar.JarOutputStream
import org.gradle.api.Project
import org.gradle.api.attributes.Usage
import org.gradle.api.tasks.Exec
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.bundling.Jar
import org.gradle.kotlin.dsl.named
import org.gradle.kotlin.dsl.register

internal fun Project.registerConsumerChecks(builds: VerificationBuilds): Unit = with(builds) {
    val isolatedGame = gameWorkspace("prepareIsolatedGame", publishedGame,
        platforms = listOf("desktop/jni", "desktop/ffm", "web/js", "web/wasm", "desktop/cpp"))
    externalTask(project, "preparePublishedGameStaticSdk", publishedGame, ":platform:desktop:cpp:prepareJNativeStaticSdk",
        isolatedGame, ":examples:TestLib:lib:builder:cpp_stage", ":examples:TestLib:lib:builder:cpp_stage_static")
    val publishedJni = externalTask(project, "verifyPublishedTestLibJni", publishedGame, ":platform:desktop:jni:run",
        isolatedGame, ":examples:TestLib:lib:builder:jni_stage")
    val publishedFfm = externalTask(project, "verifyPublishedTestLibFfm", publishedGame, ":platform:desktop:ffm:run",
        isolatedGame, ":examples:TestLib:lib:builder:ffm_stage")
    fun publishedBrowser(target: String): TaskProvider<JavaExec> {
        val title = "TestLibWeb" + target.replaceFirstChar(Char::uppercaseChar)
        val build = externalTask(project, "assemblePublished$title", publishedGame, ":platform:web:$target:assembleWeb",
            isolatedGame, ":examples:TestLib:lib:builder:web_stage")
        return browserCheck(project, "verifyPublished$title", build, target, publishedGame.resolve("platform/web/$target/build/dist/run"))
    }
    val publishedJs = publishedBrowser("js")
    val publishedWasm = publishedBrowser("wasm")
    // Stage only the C++ binding and its web classifier. A separate native SDK could hide a broken classifier.
    val webCpp = qa.resolve("web-cpp")
    val webRepo = webCpp.resolve("repository")
    val webLibrary = webCpp.resolve("lib")
    val webGame = webCpp.resolve("game")
    val prepareWebLibrary = libraryWorkspace("prepareWebCppLibrary", webLibrary, packages = webRepo)
    val prepareWebGame = gameWorkspace("prepareWebCppGame", webGame, webRepo, platforms = listOf("web/cpp"))
    val stageWebCpp = externalTask(project, "stagePublishedTestLibWebCpp", webLibrary, ":builder:cpp_stage", prepareWebLibrary)
    stageWebCpp.configure { args("-PjParserPublishTargets=web-static") }
    val webApp = externalTask(project, "assemblePublishedTestLibWebCpp", webGame, ":platform:web:cpp:assembleWeb",
        prepareWebGame, stageWebCpp)
    val publishedCppWeb = browserCheck(project, "verifyPublishedTestLibWebCpp", webApp, "cpp",
        webGame.resolve("platform/web/cpp/build/dist/run"))

    val publishedCombined = listOf("jni", "ffm").map { backend ->
        val adapter = backend.replaceFirstChar(Char::uppercaseChar)
        val builder = ":examples:TestLib:lib:builder:"
        externalTask(project, "verifyPublishedCombinedDesktop$adapter", publishedGame, ":platform:desktop:$backend:run",
            isolatedGame, builder + "${backend}_stage", builder + "cpp_stage_static").also { it.configure { args("-Pcombined") } }
    }
    val classifierCheck = tasks.register("verifySharedWebClassifiers") {
        group = "verification"
        description = "Checks ordinary classifier requests against the local SharedLib web binding."
        val binding = project(":examples:SharedLib:libD:bindings:web")
        val id = "example.shared:label-web"
        val version = binding.version
        fun runtime(classifier: String? = null) = configurations.detachedConfiguration().apply {
            isTransitive = false
            attributes.attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
            dependencies.add(project.dependencies.create("$id:$version"))
            if (classifier != null) dependencies.add(project.dependencies.create("$id:$version:$classifier"))
            resolutionStrategy.dependencySubstitution {
                substitute(module(id)).using(project(binding.path))
            }
        }
        val bindings = runtime()
        val standalone = runtime("wasm-standalone")
        val shared = runtime("wasm-shared")
        inputs.files(bindings, standalone, shared)
        doLast {
            val base = "label-web-$version"
            check(bindings.singleFile.name == "$base.jar")
            check(standalone.files.map { it.name }.toSet() == setOf("$base.jar", "$base-wasm-standalone.jar"))
            check(shared.files.map { it.name }.toSet() == setOf("$base.jar", "$base-wasm-shared.jar"))
        }
    }

    val publishedSharedWebGame = qa.resolve("published/shared-web")
    val publishedSharedWebInputs = gameWorkspace("preparePublishedSharedWeb", publishedSharedWebGame,
        platforms = listOf("web/js", "web/wasm"), sample = "shared")
    val publishedSharedWeb = externalTask(project, "assemblePublishedSharedWeb", publishedSharedWebGame,
        ":platform:web:js:assembleWeb", publishedSharedWebInputs)
    publishedSharedWeb.configure {
        args(":platform:web:wasm:assembleWeb")
        dependsOn(listOf("libA", "libB", "libC", "libD").map { ":examples:SharedLib:$it:builder:web_stage" })
    }
    val publishedSharedBrowsers = listOf("js", "wasm").map { target ->
        browserCheck(project, "verifyPublishedSharedWeb" + target.replaceFirstChar(Char::uppercaseChar), publishedSharedWeb,
            target, publishedSharedWebGame.resolve("platform/web/$target/build/dist/run"))
    }
    tasks.register("verifyPublishedNativePackaging") {
        group = "verification"
        dependsOn(classifierCheck, publishedSharedBrowsers, publishedCombined, publishedJni, publishedFfm, publishedJs, publishedWasm, publishedCppWeb, "verifyDesktopJniProjectDependency")
        dependsOn(":examples:TestLib:lib:builder:cpp_web_stage_static", ":examples:TestLib:lib:builder:cpp_stage")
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
            val builder = project(":examples:TestLib:lib:builder")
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
                val classifier = "$id-$version-$platform.jar"
                val hostJar = repo.resolve("$id/$version/$classifier")
                check(Files.mismatch(builder.project(":examples:TestLib:lib:bindings:$backend").tasks.named<Jar>("${backend}_desktop_jar").get().archiveFile.get().asFile.toPath(), hostJar.toPath()) == -1L)
                check(payload(hostJar) == listOf(nativeName))
            }
            check("native/jp_demo_testlib_testlib.h" in entries("testlib-cpp"))
            for (linkage in listOf("static", "shared")) {
                val jar = builder.project(":examples:TestLib:lib:bindings:cpp").tasks.named<Jar>("cpp_${linkage}_sdk_jar").get().archiveFile.get().asFile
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
            val webBinding = builder.project(":examples:TestLib:lib:bindings:web")
            check("web_js_jar" !in webBinding.tasks.names)
            val jar = webBinding.tasks.named<Jar>("web_wasm_jar").get().archiveFile.get().asFile
            val staged = repo.resolve("testlib-web/$version/testlib-web-$version-wasm-standalone.jar")
            check(Files.mismatch(jar.toPath(), staged.toPath()) == -1L)
            val web = payload(jar)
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
        manualInputs, ":examples:ManualLib:lib:builder:cpp_stage", ":examples:ManualLib:lib:builder:cpp_stage_static")
    val publishedManualShared = externalTask(project, "verifyPublishedManualJNativeShared", manualGame, ":platform:desktop:cpp:runJNativeShared",
        manualInputs, ":examples:ManualLib:lib:builder:cpp_stage", ":examples:ManualLib:lib:builder:cpp_stage_shared")
    tasks.named("verifyBindingsWithoutIdl") { dependsOn(publishedManual, publishedManualShared) }

    val sourceLibrary = qa.resolve("source/lib")
    val sourceGame = qa.resolve("source/game")
    val sourceInputs = libraryWorkspace("prepareTestLibSourceLibrary", sourceLibrary)
    val sourceGameInputs = gameWorkspace("prepareTestLibSourceGame", sourceGame, qa.resolve("source/empty-repository"), sourceLibrary)
    val cppTask = ":platform:desktop:cpp:"
    val localCpp = tasks.register("verifyCppProjectImplementation") {
        group = "verification"
        val desktop = ":examples:TestLib:app:platform:desktop"
        dependsOn("$desktop:jni:checkGame", "$desktop:ffm:checkGame",
            "$desktop:cpp:runJNativeStatic", "$desktop:cpp:runJNativeShared")
    }
    val combinedSourceGame = qa.resolve("source/combined-game")
    val combinedSourceInputs = gameWorkspace("prepareCombinedSourceGame", combinedSourceGame,
        qa.resolve("source/empty-repository"), platforms = listOf("desktop/jni"), includedLibrary = "testlibSource")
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
        }
    }
    val combinedFromSource = externalTask(project, "verifyCombinedFromSource", combinedSourceGame,
        ":platform:desktop:jni:run", combinedSourceInputs, sourceInputs)
    combinedFromSource.configure {
        args(":platform:desktop:jni:installDist", "-Pcombined")
        doLast {
            val libs = combinedSourceGame.resolve("launchers/desktop/jni/build/install/jni/lib")
            check(libs.listFiles().orEmpty().count { it.name.startsWith("game_native-runtime-") } == 1)
            check(libs.listFiles().orEmpty().none { it.name.startsWith("testlib-runtime-") || it.name.startsWith("testlib-native-") })
        }
    }
    tasks.named("verifyPublishedNativePackaging") { dependsOn(combinedFromSource) }

    val jniTask = LibraryTask.desktopName("jni", "release")
    val ffmTask = LibraryTask.desktopName("ffm", "release")
    val sourceTask = externalTask(project, "verifyPublishedBuilderPlugin", sourceLibrary, ":builder:$jniTask", sourceInputs)
    val sourceJni = externalTask(project, "verifyDesktopJniProjectDependency", combinedSourceGame,
        ":platform:desktop:jni:run", combinedSourceInputs, sourceInputs)
    sourceJni.configure {
        dependsOn(sourceTask)
        mustRunAfter(combinedFromSource)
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
                jar.write("foreign classifier selection check".toByteArray())
                jar.closeEntry()
            }
            val settings = customLibrary.resolve("settings.gradle.kts")
            settings.writeText(settings.readText().replace(":bindings:", ":adapters:") +
                "\nproject(\":base\").projectDir = file(\"inputs\")\n")
            settings.appendText("include(\":game\")\n")
            customLibrary.resolve("game/build.gradle.kts").writeText("""
                plugins { application }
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
            """.trimIndent())
            customLibrary.resolve("adapters/jni/build.gradle.kts").appendText("\n" + """
                configurations.consumable("additionalDesktopNatives") {
                    attributes.attribute(Attribute.of("com.github.xpenatan.jparser.target", String::class.java), "$foreignTarget")
                    outgoing.artifact(rootProject.file("imports/${importedJni.name}")) { classifier = "$foreignTarget" }
                }
            """.trimIndent())
            customLibrary.resolve("adapters/web/build.gradle.kts").appendText("\n" + """
                val wasmJar = tasks.register<Jar>("web_browser_jar") {
                    dependsOn(":builder:web_release_compile_wasm")
                    archiveBaseName.set("manual-web")
                    archiveClassifier.set("browser-wasm")
                    from(project(":builder").layout.buildDirectory.dir("browser/web_wasm/lib")) { include("manual.js", "manual.wasm") }
                }
                configurations.consumable("wasmNatives") {
                    attributes.attribute(Attribute.of("com.github.xpenatan.jparser.target", String::class.java), "wasm-standalone")
                    outgoing.artifact(wasmJar)
                }
            """.trimIndent())
        }
    }
    val verifyCustomLayout = externalTask(project, "verifyCustomLibraryLayout", customLibrary, ":builder:web_stage", customLayoutInputs)
    verifyCustomLayout.configure {
        args("--configure-on-demand", ":builder:$jniTask", ":game:run", ":builder:jni_stage", ":builder:$ffmTask", ":builder:web_wasm_release")
        doLast {
            // Launch independently so a dependency on native compilation cannot hide behind the JNI build.
            val run = gradleCommand(":game:run") + "--console=plain"
            val report = command(customLibrary, run)
            val nativeTask = Regex("""(?m)^> Task :(builder:jni_|adapters:jni:jni_)""")
            check(report.lineSequence().any { it.trim() == "pass" } && !nativeTask.containsMatchIn(report)) { report }
            val host = com.github.xpenatan.jparser.builder.Builder.hostPlatform()
            val classifier = customLibrary.resolve("adapters/jni/build/libs/manual-jni-0.1.0-$host.jar").toPath()
            val saved = Files.move(classifier, classifier.resolveSibling("held-classifier.jar"))
            try {
                val failure = runCatching { command(customLibrary, run) }.exceptionOrNull()?.message.orEmpty()
                check(System.mapLibraryName("manual") in failure && !nativeTask.containsMatchIn(failure)) { failure }
            } finally {
                Files.move(saved, classifier, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }
            val web = customRepository.resolve("example/manual/manual-web/0.1.0")
            val webVariants = JsonParser.parseString(web.resolve("manual-web-0.1.0.module").readText())
                .asJsonObject.getAsJsonArray("variants").map { it.asJsonObject }
            val webTargets = webVariants.associateBy { it.getAsJsonObject("attributes").get("com.github.xpenatan.jparser.target").asString }
            check("js" !in webTargets && web.resolve("manual-web-0.1.0-browser-wasm.jar").isFile)
            check(webTargets.getValue("wasm-standalone").getAsJsonArray("files").single().asJsonObject.get("name").asString == "manual-web-0.1.0-browser-wasm.jar")
            val published = customRepository.resolve("example/manual/manual-jni/0.1.0")
            check(Files.mismatch(importedJni.toPath(), published.resolve(importedJni.name).toPath()) == -1L)
            val metadata = JsonParser.parseString(published.resolve("manual-jni-0.1.0.module").readText()).asJsonObject
            val targets = metadata.getAsJsonArray("variants").map { it.asJsonObject }.associate { variant ->
                val target = variant.getAsJsonObject("attributes").get("com.github.xpenatan.jparser.target").asString
                target to variant.getAsJsonArray("files").map { it.asJsonObject.get("name").asString }.toSet()
            }
            check("local" !in targets && targets["bindings"] == setOf("manual-jni-0.1.0.jar")) {
                "Local runtime leaked into the published Java binding: $targets"
            }
            for (target in listOf(foreignTarget, host)) {
                check(targets[target] == setOf("manual-jni-0.1.0.jar", "manual-jni-0.1.0-$target.jar"))
            }
            check(customLibrary.resolve("builder/build/browser/web_wasm/lib/manual.js").isFile &&
                customLibrary.resolve("builder/build/browser/web_wasm/lib/manual.wasm").isFile) {
                "Expected the Wasm library and its JavaScript glue under the configured output directory"
            }
            for (module in listOf("core", "adapters/jni", "adapters/ffm")) {
                check(customLibrary.resolve("$module/build/classes/java/main/demo/manual/MathLibrary.class").isFile) {
                    "Missing compiled ManualLib facade in $module"
                }
            }
        }
    }

    // Exercise custom JNI and web project names with the TestLib sources.
    val mixedLibrary = qa.resolve("source/testlib-mixed-layout")
    val mixedInputs = libraryWorkspace("prepareTestLibMixedLayout", mixedLibrary)
    mixedInputs.configure {
        doLast {
            val settings = mixedLibrary.resolve("settings.gradle.kts")
            settings.writeText(settings.readText() + """

                project(":bindings:jni").apply { projectDir = file("bindings/jni"); name = "TestLib-jni" }
                project(":bindings:web").apply { projectDir = file("bindings/web"); name = "browser" }
            """.trimIndent())
            val builder = project(":examples:TestLib:lib:builder").buildFile.readText()
            mixedLibrary.resolve("builder/build.gradle.kts").writeText(builder + """

                jParser {
                    moduleName.set("TestLib")
                    moduleJNISuffix.set("bindings/TestLib-jni")
                    moduleWebSuffix.set("bindings/browser")
                }
            """.trimIndent())
        }
    }
    val verifyTestLibLayout = externalTask(project, "verifyTestLibModuleLayout", mixedLibrary, ":builder:$jniTask", mixedInputs)
    verifyTestLibLayout.configure {
        args(":builder:$ffmTask", ":builder:web_wasm_release")
        doLast {
            check(mixedLibrary.resolve("bindings/web/build/emscripten/web_wasm/lib/testlib.wasm").isFile)
            for ((module, adapter) in mapOf("bindings/jni" to "Jni", "bindings/ffm" to "Ffm")) {
                val source = mixedLibrary.resolve("$module/src/main/java/demo/testlib/TestLib$adapter.java")
                check(source.isFile) { "Expected generated source in $source" }
                val compiled = mixedLibrary.resolve("$module/build/classes/java/main/demo/testlib/TestLib$adapter.class")
                check(compiled.isFile) { "Expected the TestLib adapter in $compiled" }
            }
        }
    }

    val verifyCleanBindings = externalTask(project, "verifyCleanGeneratedBindings", mixedLibrary, ":builder:clean", verifyTestLibLayout)
    verifyCleanBindings.configure {
        val roots = listOf("core", "bindings/jni", "bindings/ffm", "bindings/web", "bindings/cpp").map {
            mixedLibrary.resolve("$it/src/main/java")
        }
        val handwritten = roots.first().resolve("demo/testlib/GameHelper.java")
        val contents = "package demo.testlib; class GameHelper {}\n"
        fun hasBindings(root: File) = ModuleJavaSources.ownedFiles("testlib", root).isNotEmpty()
        doFirst {
            check(roots.all(::hasBindings)) { "Expected generated sources in each Java module before clean" }
            handwritten.writeText(contents)
        }
        doLast {
            check(roots.none(::hasBindings)) { "Generated TestLib sources survived clean" }
            check(handwritten.readText() == contents) { "Clean changed a handwritten source" }
        }
    }

    val consumerTask = externalTask(project, "verifyPublishedGameBindings", publishedGame, cppTask + "generateJNativeBindings",
        isolatedGame, ":examples:TestLib:lib:builder:cpp_stage")
    consumerTask.configure {
        doLast {
            val bindings = publishedGame.resolve("platform/desktop/cpp/build/generated/jparser/jnative")
            val adapter = bindings.resolve("java/demo/testlib/natives/TestLibNatives.java")
            check("@NativeImport" in adapter.readText()) { "Expected jNative imports in $adapter" }
            check(bindings.resolve("exports.txt").readLines() == listOf("demo.testlib.natives.TestLibNatives"))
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
                        check(binary.entries().asSequence().none { it.name.startsWith("demo/") || it.name.startsWith("com/github/xpenatan/jparser/verification/") }) {
                            "Example and verification classes must stay out of $jar"
                        }
                        val descriptors = binary.entries().asSequence().map { it.name }
                            .filter { it.startsWith("META-INF/gradle-plugins/") && it.endsWith(".properties") }.toList()
                        check(descriptors == listOf("META-INF/gradle-plugins/$libraryId.properties")) { "Unexpected plugins: $descriptors" }
                        val marker = binary.getJarEntry(descriptors.single())
                        val descriptor = Properties().apply { binary.getInputStream(marker).use(::load) }
                        val implementation = descriptor.getProperty("implementation-class").replace('.', '/')
                        check(binary.getJarEntry("$implementation.class") != null) { "Missing $implementation in $jar" }
                        val sources = jar.resolveSibling(jar.nameWithoutExtension + "-sources.jar")
                        val metadata = jar.resolveSibling(jar.nameWithoutExtension + ".module")
                        val variants = metadata.reader().use { JsonParser.parseReader(it).asJsonObject.getAsJsonArray("variants") }
                        val sourceVariant = variants.map { it.asJsonObject }.single {
                            it.getAsJsonObject("attributes").get("org.gradle.docstype")?.asString == "sources"
                        }
                        check(sourceVariant.getAsJsonArray("files").size() == 1) { "Expected one sources artifact in $metadata" }
                        JarFile(sources).use { archive ->
                            val entries = archive.entries().asSequence().toList()
                            val path = "$implementation.kt"
                            val entry = checkNotNull(entries.singleOrNull { it.name == path }) {
                                "Expected $path for $libraryId in $sources"
                            }
                            val original = checkout.resolve("gradle-plugin/src/main/kotlin/$path").readBytes()
                            check(archive.getInputStream(entry).use { it.readBytes().contentEquals(original) }) {
                                "Published Kotlin source differs from $path"
                            }
                            check(entries.none {
                                it.name.endsWith(".kts") || it.name.endsWith(".gradle") || it.name.endsWith(".groovy") ||
                                    it.name.startsWith("demo/") || it.name.startsWith("com/github/xpenatan/jparser/verification/")
                            }) { "Unexpected build script or verification source in $sources" }
                        }
                    }
                }
            }
            check(commits.size == 1)
            val marker = toolsRepo.resolve(libraryId.replace('.', '/') + "/$libraryId.gradle.plugin/$snapshot")
            check(marker.listFiles().orEmpty().any { it.extension == "pom" && "<version>$snapshot</version>" in it.readText() })
        }
    }

    val modes = listOf("Static", "Shared")
    for (mode in modes) {
        val task = cppTask + "runJNative$mode"
        externalTask(project, "verifyJNative${mode}FromSource", sourceGame, task, sourceInputs, sourceGameInputs)
        externalTask(project, "verifyIsolatedJNative$mode", publishedGame, task, isolatedGame,
            ":examples:TestLib:lib:builder:cpp_stage", ":examples:TestLib:lib:builder:cpp_stage_${mode.lowercase()}").configure {
            doLast {
                check(!publishedGame.resolve("../lib").exists())
                val build = publishedGame.resolve("platform/desktop/cpp/build")
                val dist = build.resolve("dist/jnative-" + mode.lowercase())
                val binary = dist.resolve(if (windows) "cpp.exe" else "cpp")
                val dependencies = imports(binary)
                check(dependencies.contains(nativeName, ignoreCase = true) == (mode == "Shared"))
                if (mode == "Shared" && !windows && !mac) {
                    check("\$ORIGIN" in dependencies && build.absolutePath !in dependencies) {
                        "The shared executable must load $nativeName from its distribution: $dependencies"
                    }
                }
                check(dist.resolve(nativeName).isFile == (mode == "Shared"))
                check("@NativeImport" in build.resolve("generated/jparser/jnative/java/demo/testlib/natives/TestLibNatives.java").readText())
            }
        }
    }

    val binaryWork = qa.resolve("prebuilt")
    val binaryRepo = binaryWork.resolve("repository")
    val engineSdk = binaryWork.resolve("engine-sdk")
    val engineBuild = verificationBuild.resolve("prebuilt")
    val configureEngine = tasks.register<Exec>("configurePrebuiltTestLibEngine") {
        val builder = project(":examples:TestLib:lib:builder")
        dependsOn(builder.path + ":api_generate_sources")
        commandLine("cmake", "-S", builder.file("src/main/cpp/engine"), "-B", engineBuild, "-DCMAKE_BUILD_TYPE=Release",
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
    val binaryLibrary = binaryWork.resolve("lib")
    val binaryGame = binaryWork.resolve("game")
    val binaryInputs = libraryWorkspace("preparePrebuiltLibrary", binaryLibrary, packages = binaryRepo, prebuilt = engineSdk)
    val prebuiltInputs = tasks.register("preparePrebuiltTestLib") { dependsOn(installEngine, binaryInputs) }
    val binaryConsumer = gameWorkspace("prepareBinaryConsumer", binaryGame, binaryRepo)
    val stageJni = externalTask(project, "stagePrebuiltTestLibJni", binaryLibrary, ":builder:jni_stage", prebuiltInputs)
    val stageShared = externalTask(project, "stagePrebuiltTestLibSharedSdk", binaryLibrary, ":builder:cpp_stage_shared", stageJni)
    stageShared.configure { args(":builder:cpp_stage") }
    val stageStatic = externalTask(project, "stagePrebuiltTestLibStaticSdk", binaryLibrary, ":builder:cpp_stage_static", stageShared)
    val binaryJvm = externalTask(project, "verifyPrebuiltTestLibJni", binaryGame, ":platform:desktop:jni:run", stageJni, binaryConsumer)
    val binaryStaticGame = externalTask(project, "verifyPrebuiltTestLibStatic", binaryGame, cppTask + "runJNativeStatic", stageStatic, binaryConsumer)
    val binarySharedGame = externalTask(project, "verifyPrebuiltTestLibShared", binaryGame, cppTask + "runJNativeShared", stageShared, binaryConsumer)
    tasks.register("verifyPrebuiltInputs") {
        group = "verification"
        dependsOn(binaryJvm, binaryStaticGame, binarySharedGame)
        doLast {
            val headers = binaryRepo.resolve("example/testlib/testlib-headers/0.1.0/testlib-headers-0.1.0.jar")
            JarFile(headers).use { jar ->
                val entry = jar.entries().asSequence().single { it.name == "include/jparser/NativeTypes.hpp" }
                val packaged = jar.getInputStream(entry).use { it.readBytes() }
                check(packaged.contentEquals(engineSdk.resolve(entry.name).readBytes())) { "Unexpected ${entry.name} in $headers" }
            }
        }
    }

    val edit = qa.resolve("edit")
    val editLibrary = edit.resolve("lib")
    val editGame = edit.resolve("game")
    val editLibraryInputs = libraryWorkspace("prepareSourceEditLibrary", editLibrary)
    val editGameInputs = gameWorkspace("prepareSourceEditGame", editGame, edit.resolve("empty-repository"), editLibrary)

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
                for (task in listOf(":api_generate_sources", ":generateJNativeBindings", ":platform:desktop:cpp:compileJava")) {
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
            if (mode == "Shared" || library == "libD") listOf("$builder:cpp_stage", "$builder:cpp_stage_shared")
            else listOf("$builder:cpp_stage")
        }
        externalTask(project, "verifySharedLibJNative$mode", sharedNativeGame, cppTask + "runJNative$mode", sharedGameInputs, archives)
    }
    val allStaticGame = qa.resolve("cpp-classifiers")
    val allStaticInputs = gameWorkspace("prepareAllStaticGame", allStaticGame, platforms = listOf("desktop/cpp"), sample = "shared")
    val cppPublications = listOf("libA", "libB", "libC", "libD").map { ":examples:SharedLib:$it:builder:cpp_stage" }
    val mixedClassifiers = externalTask(project, "verifyPublishedCppMixedClassifiers", allStaticGame, cppTask + "runJNativeStatic",
        allStaticInputs, cppPublications, ":examples:SharedLib:libD:builder:cpp_stage_shared")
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
        dependsOn(publishedJni, publishedFfm, publishedJs, publishedWasm, publishedCppWeb, "verifyTargetSelection")
        dependsOn("verifyIsolatedJNativeStatic", "verifyIsolatedJNativeShared", verifyCleanBindings, verifyCustomLayout, "verifyNativeC",
            ":examples:TestLib:app:platform:desktop:ffm:verifyDistributionFailures", "verifyNativeOnlyEdit", "verifyPrebuiltInputs")
    }
}
