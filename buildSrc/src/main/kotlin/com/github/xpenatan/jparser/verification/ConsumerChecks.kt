package com.github.xpenatan.jparser.verification

import com.google.gson.JsonParser
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Properties
import java.util.jar.JarEntry
import java.util.jar.JarFile
import java.util.jar.JarOutputStream
import org.gradle.api.Project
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
        isolatedGame, ":examples:TestLib:lib:builder:stageNativeStatic")
    val publishedJni = externalTask(project, "verifyPublishedTestLibJni", publishedGame, ":platform:desktop:jni:run",
        isolatedGame, ":examples:TestLib:lib:builder:stageJni")
    val publishedFfm = externalTask(project, "verifyPublishedTestLibFfm", publishedGame, ":platform:desktop:ffm:run",
        isolatedGame, ":examples:TestLib:lib:builder:stageFfm")
    fun publishedBrowser(target: String): TaskProvider<JavaExec> {
        val title = "TestLibWeb" + target.replaceFirstChar(Char::uppercaseChar)
        val stage = when (target) {
            "js" -> "stageWebJs"
            "wasm" -> "stageWeb"
            else -> error("Unknown web launcher $target")
        }
        val build = externalTask(project, "assemblePublished$title", publishedGame, ":platform:web:$target:assembleWeb",
            isolatedGame, ":examples:TestLib:lib:builder:$stage")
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
    val stageWebCpp = externalTask(project, "stagePublishedTestLibWebCpp", webLibrary, ":builder:stageCpp", prepareWebLibrary)
    stageWebCpp.configure { args("-PjParserPublishTargets=web-static") }
    val webApp = externalTask(project, "assemblePublishedTestLibWebCpp", webGame, ":platform:web:cpp:assembleWeb",
        prepareWebGame, stageWebCpp)
    val publishedCppWeb = browserCheck(project, "verifyPublishedTestLibWebCpp", webApp, "cpp",
        webGame.resolve("platform/web/cpp/build/dist/run"))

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
        dependsOn(publishedSharedBrowsers, publishedCombined, publishedJni, publishedFfm, publishedJs, publishedWasm, publishedCppWeb, "verifyDesktopJniProjectDependency")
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
                val module = project(":examples:TestLib:lib:bindings:teavm")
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
    val localCpp = tasks.register("verifyCppProjectImplementation") {
        group = "verification"
        val desktop = ":examples:TestLib:app:platform:desktop"
        dependsOn("$desktop:jni:checkGame", "$desktop:ffm:checkGame",
            "$desktop:cpp:runJNativeStatic", "$desktop:cpp:runJNativeShared")
    }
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
                jParser {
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
        from(manualApp.file("core/src/main/java")) {
            exclude("demo/game/BuildManualLibApp.java")
            into("game/src/main/java")
        }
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
                import com.github.xpenatan.jparser.builder.tool.LibraryBackend
                plugins {
                    application
                    id("com.github.xpenatan.jParser.consumer")
                }
                jParser { combinedBackend.set(LibraryBackend.JNI) }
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
                    attributes.attribute(com.github.xpenatan.jparser.gradle.bindingTarget, "$foreignTarget")
                    outgoing.artifact(file("../../imports/${importedJni.name}")) { classifier = "$foreignTarget" }
                }
            """.trimIndent())
            customLibrary.resolve("adapters/teavm/build.gradle.kts").writeText("""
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
                project(":bindings:teavm").apply { projectDir = file("bindings/teavm"); name = "browser" }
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
            check(migratedLibrary.resolve("bindings/teavm/build/emscripten/web_wasm/lib/testlib.wasm").isFile)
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
        val roots = listOf("core", "bindings/jni", "bindings/ffm", "bindings/teavm", "bindings/cpp").map {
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
                        val entryPoints = pluginIds.associateWith { id ->
                            val entry = checkNotNull(binary.getJarEntry("META-INF/gradle-plugins/$id.properties")) { "Missing plugin marker $id" }
                            val descriptor = Properties().apply { binary.getInputStream(entry).use(::load) }
                            val implementation = descriptor.getProperty("implementation-class").replace('.', '/')
                            check(binary.getJarEntry("$implementation.class") != null) { "Missing $implementation in $jar" }
                            "$implementation.kt"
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
                            for ((id, path) in entryPoints) {
                                val entry = checkNotNull(entries.singleOrNull { it.name == path }) {
                                    "Expected $path for $id in $sources"
                                }
                                val original = checkout.resolve("gradle-plugin/src/main/kotlin/$path").readBytes()
                                check(archive.getInputStream(entry).use { it.readBytes().contentEquals(original) }) {
                                    "Published Kotlin source differs from $path"
                                }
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
        dependsOn(builder.path + ":generateBindings")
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
    val stageJni = externalTask(project, "stagePrebuiltTestLibJni", binaryLibrary, ":builder:stageJni", prebuiltInputs)
    val stageShared = externalTask(project, "stagePrebuiltTestLibSharedSdk", binaryLibrary, ":builder:stageNativeShared", stageJni)
    val stageStatic = externalTask(project, "stagePrebuiltTestLibStaticSdk", binaryLibrary, ":builder:stageNativeStatic", stageShared)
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
                val adapters = listOf("jni", "ffm", "teavm", "cpp")
                val tasks = adapters.map { ":bindings:$it:jar" }
                command(editLibrary, gradleCommand(tasks.first()) + tasks.drop(1))
                return adapters.map { backend ->
                    val suffix = if (backend == "teavm") "web" else backend
                    digest(editLibrary.resolve("bindings/$backend/build/libs/testlib-$suffix-0.1.0.jar"))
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
        dependsOn(publishedJni, publishedFfm, publishedJs, publishedWasm, publishedCppWeb, "verifyTargetSelection")
        dependsOn("verifyIsolatedJNativeStatic", "verifyIsolatedJNativeShared", verifyCleanBindings, verifyCustomLayout, "verifyNativeC",
            ":examples:TestLib:app:platform:desktop:ffm:verifyDistributionFailures", "verifyNativeOnlyEdit", "verifyPrebuiltInputs")
    }
}
