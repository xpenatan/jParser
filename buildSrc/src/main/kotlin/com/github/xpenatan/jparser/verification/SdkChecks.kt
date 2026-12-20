package com.github.xpenatan.jparser.verification

import com.github.xpenatan.jparser.builder.LibraryTask

import com.github.xpenatan.jparser.gradle.JParserExtension
import java.io.File
import java.nio.file.Files
import java.util.jar.JarFile
import org.gradle.api.Project
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.Sync
import org.gradle.api.tasks.bundling.Jar
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.register
import org.gradle.process.CommandLineArgumentProvider

internal fun Project.registerSdkChecks(checks: VerificationBuilds) {
    // Resolve the staged SDK in the project that owns these tasks, including under --parallel.
    fun runtime(name: String) = configurations.detachedConfiguration(
        *checks.tools.configurations.getByName(name).allDependencies.map { it.copy() }.toTypedArray()
    )
    val standaloneRuntime = runtime("sdkRuntime")
    val nativeRuntime = runtime("nativeRuntime")
    val jvmRuntime = runtime("jvmRuntime")
    val webRuntime = runtime("webRuntime")
    val standalone = checks.qa.resolve("standalone-testlib/lib/builder")
    val sample = project(":examples:TestLib")

    // Compile just the two build programs with the standalone checks against the staged SDK.
    val compileStandalone = tasks.register<JavaCompile>("compileStandaloneBuilder") {
        dependsOn(":prepareSnapshot")
        source(checks.inputs.resolve("sdk"))
        source(sample.file("lib/builder/src/main/java/demo/testlib/build/BuildLib.java"))
        source(sample.file("app/platform/desktop/cpp/src/main/java/demo/game/BuildTestLibApp.java"))
        classpath = standaloneRuntime
        destinationDirectory.set(checks.qa.resolve("standalone-testlib/classes"))
        options.release.set(25)
        options.encoding = "UTF-8"
    }
    val standaloneClasspath = files(compileStandalone.flatMap { it.destinationDirectory }, standaloneRuntime)
    val standaloneInputs = tasks.register<Sync>("prepareStandaloneBuilder") {
        from(sample.file("lib/builder/src/main/cpp")) { into("src/main/cpp") }
        from(sample.file("app/core/src/main/java")) { into("game-src/core") }
        for (backend in listOf("jni", "ffm", "cpp")) {
            from(sample.file("app/platform/desktop/$backend/src/main/java")) {
                exclude("demo/game/BuildTestLibApp.java")
                into("game-src/desktop/$backend")
            }
        }
        from(checks.inputs.resolve("loader")) { into("game-src/loader") }
        into(standalone)
        preserve { include("build/**") }
    }
    val standaloneLibrary = tasks.register<JavaExec>("buildStandaloneLibrary") {
        dependsOn(standaloneInputs)
        workingDir(standalone)
        classpath = standaloneClasspath
        mainClass.set("demo.testlib.build.BuildLib")
        doFirst { standalone.resolve("../bindings/web").mkdirs() }
    }

    val prebuiltBuilder = checks.qa.resolve("prebuilt/standalone/lib/builder")
    val prebuiltInput = tasks.register<Sync>("prepareStandalonePrebuilt") {
        from(rootProject.file("examples/TestLib/lib/builder/src/main/cpp")) { include("TestLib.idl") }
        into(prebuiltBuilder.resolve("src/main/cpp"))
    }
    val standalonePrebuilt = tasks.register<JavaExec>("verifyStandalonePrebuilt") {
        group = "verification"
        dependsOn(prebuiltInput, "installPrebuiltTestLibEngine")
        workingDir(prebuiltBuilder)
        classpath = standaloneClasspath
        mainClass.set("demo.testlib.build.BuildLib")
        args(checks.qa.resolve("prebuilt/engine-sdk"))
        doLast {
            val output = prebuiltBuilder.resolve("build/standalone")
            val sdk = output.listFiles().orEmpty().single { it.name.startsWith("testlib-cpp-") && it.name.endsWith("-static.jar") }
            JarFile(sdk).use { jar ->
                check(jar.getEntry("include/testlib/TestLib.hpp") != null)
                check(jar.entries().asSequence().any { it.name.contains("testlib_engine_static") })
            }
            logger.lifecycle("Standalone TestLib prebuilt SDK pass")
        }
    }
    tasks.named("verifyPrebuiltInputs") { dependsOn(standalonePrebuilt) }
    val standaloneAdapters = tasks.register<JavaExec>("checkStandaloneAdapters") {
        dependsOn(standaloneLibrary)
        workingDir(standalone)
        classpath = standaloneClasspath
        mainClass.set("demo.game.StandaloneAdapters")
        argumentProviders.add(CommandLineArgumentProvider { listOf(jvmRuntime.asPath, webRuntime.asPath, nativeRuntime.asPath) })
    }
    val standaloneGame = tasks.register<JavaExec>("runStandaloneBuilderGame") {
        dependsOn(standaloneAdapters)
        workingDir(standalone)
        classpath = standaloneClasspath
        mainClass.set("demo.game.StandaloneGame")
        argumentProviders.add(CommandLineArgumentProvider { listOf(nativeRuntime.asPath) })
        val runtime = standaloneRuntime.incoming.resolutionResult
        doFirst {
            val kotlin = runtime.allComponents.mapNotNull { it.moduleVersion }.filter { it.group.startsWith("org.jetbrains.kotlin") }
            check(kotlin.isEmpty()) { "Unexpected Kotlin dependency on the standalone classpath: $kotlin" }
        }
    }
    tasks.register("verifyStandaloneBuilder") {
        group = "verification"
        description = "Runs TestLib with the published Builder SDK and compares its library and game bindings with Gradle."
        val library = project(":examples:TestLib:lib:builder")
        val archives = listOf("jni_desktop_jar", "ffm_desktop_jar", "cpp_static_sdk_jar", "web_wasm_jar")
        val names = listOf("jni", "ffm").map { LibraryTask.desktopName(it, "release") } +
            LibraryTask.desktopName("cpp", "release_static") + "web_wasm_release"
        val builds = names.map { "${library.path}:$it" }
        dependsOn(standaloneGame, "verifyPublishedGameBindings", builds)
        doLast {
            val output = standalone.resolve("build/standalone")
            val plan = library.extensions.getByType<JParserExtension>().sdk().plan()
            val expectedPlan = plan.describe()
            val actualPlan = output.resolve("plan.txt").readLines()
            check(expectedPlan == actualPlan) {
                "Different library plans. Gradle only ${expectedPlan - actualPlan}. Java only ${actualPlan - expectedPlan}"
            }
            val selections = plan.targets()
            val targets = selections.distinctBy { it.backend() to it.platform() }
            logger.lifecycle("Matched Gradle and Java library plans for ${targets.size} targets and ${selections.size} selections")
            fun normalizedCMake(builder: File, build: File, variant: String): String =
                build.resolve("cmake/$variant/CMakeLists.txt").readText()
                    .replace(build.canonicalFile.invariantSeparatorsPath, "<build>")
                    .replace(builder.canonicalFile.invariantSeparatorsPath, "<builder>")
            val pluginOutput = library.layout.buildDirectory.get().asFile
            for (variant in listOf("jni-shared", "ffm-shared", "static", "web_wasm")) {
                val preset = "cmake/$variant/CMakePresets.json"
                check(pluginOutput.resolve(preset).readText() == output.resolve(preset).readText()) {
                    "Different Java and Gradle presets for $variant"
                }
                check(normalizedCMake(standalone, output, variant) == normalizedCMake(library.projectDir, pluginOutput, variant)) {
                    "Different Java and Gradle CMake declarations for $variant"
                }
            }
            logger.lifecycle("Matched Java and Gradle CMake projects for JNI, FFM, C++ and web")
            fun archive(file: File) = JarFile(file).use { jar ->
                val entries = jar.entries().asSequence().filterNot { it.isDirectory }.map { it.name }.sorted().toList()
                entries to jar.manifest.mainAttributes
            }
            for (name in archives) {
                val owner = library.parent!!.project("bindings:${name.substringBefore('_')}")
                val pluginJar = (owner.tasks.getByName(name) as Jar).archiveFile.get().asFile
                val sdkJar = output.resolve(pluginJar.name)
                check(archive(pluginJar) == archive(sdkJar)) { "Different archive entries or manifest for $pluginJar and $sdkJar" }
                logger.lifecycle("Matched JAR entries and manifest in ${pluginJar.name}")
            }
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
            compare(checks.publishedGame.resolve("platform/desktop/cpp/build/generated/jparser/jnative"), standalone.resolve("build/game/bindings"))
        }
    }
}
