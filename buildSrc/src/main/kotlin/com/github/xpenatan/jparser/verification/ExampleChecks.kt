package com.github.xpenatan.jparser.verification

import com.github.xpenatan.jparser.builder.LibraryBindings
import com.github.xpenatan.jparser.gradle.JParserExtension
import org.gradle.api.Project
import org.gradle.api.tasks.bundling.Jar
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.named
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.kotlin.dsl.register

internal fun Project.registerExampleChecks(checks: VerificationBuilds) {
    val exampleGames = project(":examples").childProjects.values.toList()
    registerGradleLayoutCheck(exampleGames)

    tasks.register<JavaExec>("installChromium") {
        group = "verification"
        classpath = checks.toolClasspath(project)
        mainClass.set("com.microsoft.playwright.CLI")
        args("install", "chromium")
    }

    val bufferClasses = tasks.register<JavaCompile>("compileSharedBuffers") {
        source(checks.inputs.resolve("interop"))
        val test = project(":examples:TestLib:app:platform:desktop:jni")
        val shared = project(":examples:SharedLib:app:platform:desktop:ffm")
        classpath = files(test.tasks.named<JavaExec>("run").get().classpath, shared.tasks.named<JavaExec>("run").get().classpath)
        destinationDirectory.set(checks.qa.resolve("interop/classes"))
        options.release.set(25)
    }

    // Keep the two applications independent. The integration check alone loads both bindings.
    fun exchange(test: String, shared: String) = tasks.register<JavaExec>("verifyBuffers${test.uppercase()}${shared.uppercase()}") {
        group = "verification"
        val testApp = project(":examples:TestLib:app:platform:desktop:$test")
        val sharedApp = project(":examples:SharedLib:app:platform:desktop:$shared")
        dependsOn(testApp.tasks.named("checkGame"), sharedApp.tasks.named("checkGame"))
        classpath = files(bufferClasses, testApp.tasks.named<JavaExec>("run").get().classpath,
            sharedApp.tasks.named<JavaExec>("run").get().classpath)
        mainClass.set("demo.interop.SharedMemory")
        jvmArgs("--enable-native-access=ALL-UNNAMED")
        if (test == "jni") args("testlib", "corelib", "writer") else args("writer", "corelib", "testlib")
    }
    val exchanges = listOf(exchange("jni", "ffm"), exchange("ffm", "jni"))
    tasks.register("verifySharedBuffers") {
        group = "verification"
        dependsOn(exchanges)
    }

    tasks.register("verifyDesktopExamples") {
        dependsOn(exchanges)
        group = "verification"
        description = "Run all three apps on JNI, FFM and statically and dynamically linked jNative executables."
        for (example in exampleGames) {
            val desktop = "${example.path}:app:platform:desktop"
            dependsOn("$desktop:jni:checkGame", "$desktop:ffm:checkGame",
                "$desktop:cpp:runJNativeStatic", "$desktop:cpp:runJNativeShared")
        }
    }

    fun platformExamples(name: String, descriptionText: String, vararg tasksToRun: String) {
        tasks.register(name) {
            group = "verification"
            description = descriptionText
            for (sample in exampleGames) {
                dependsOn(tasksToRun.map { "${sample.path}:app:platform:$it" })
            }
        }
    }

    platformExamples("verifyJniExamples", "Run all desktop JNI apps with the selected native libraries.", "desktop:jni:checkGame")
    platformExamples("buildAndroidExamples", "Assemble and verify JNI APKs and C++ executables for the selected ABI.", "android:cpp:checkBinaries")
    platformExamples("verifyAndroidExamples", "Run all example apps on the selected adb device.", "android:cpp:checkBinaries", "android:cpp:runJNativeStatic", "android:jni:checkGame")
    platformExamples("buildIosExamples", "Link all examples for the selected iOS architecture.", "ios:cpp:buildJNativeStatic")
    platformExamples("verifyIosExamples", "Run all examples on the selected iOS simulator.", "ios:cpp:runJNativeStatic")
    platformExamples("verifyBrowserExamples", "Run all browser apps in Chromium.", "web:cpp:checkGame", "web:js:checkGame", "web:wasm:checkGame")

    fun exampleLaunchTasks(example: String): List<String> {
        val platforms = ":examples:$example:app:platform"
        return listOf(
            "$platforms:desktop:jni:checkGame", "$platforms:desktop:ffm:checkGame",
            "$platforms:web:js:checkGame", "$platforms:web:wasm:checkGame", "$platforms:web:cpp:checkGame"
        )
    }

    tasks.register("verifyCombinedNatives") {
        group = "verification"
        description = "Runs each desktop game with one combined artifact on JNI and FFM."
        for (sample in exampleGames) {
            val app = "${sample.path}:app:platform"
            dependsOn("$app:desktop:jni:checkCombinedGame", "$app:desktop:ffm:checkCombinedGame")
        }
    }

    tasks.register("verifyTestLib") {
        group = "verification"
        description = "Checks TestLib on JNI, FFM, both TeaVM app formats and C++ WebAssembly."
        dependsOn(exampleLaunchTasks("TestLib"))
    }

    val verifyExamples = tasks.register("verifyExamples") {
        dependsOn("verifyWebIdl", "verifySharedBuffers")
        group = "verification"
        description = "Runs every desktop and web example and checks the console output for success and failure."
        dependsOn(exampleGames.flatMap { exampleLaunchTasks(it.name) })
        for (example in exampleGames) {
            val cpp = "${example.path}:app:platform:desktop:cpp"
            dependsOn("$cpp:runJNativeStatic", "$cpp:runJNativeShared")
        }
        for (builder in project(":examples").subprojects.filter { it.name == "builder" }) {
            dependsOn("${builder.path}:web_wasm_release")
        }
        dependsOn(":examples:TestLib:app:platform:desktop:ffm:verifyDistributionFailures",
            ":examples:SharedLib:app:platform:desktop:ffm:verifyWrongCoreAbiSdk")
    }

    tasks.register("verifyBindingsWithoutIdl") {
        group = "verification"
        dependsOn(exampleLaunchTasks("ManualLib"))
    }
    tasks.register("verifyBindingContracts") {
        group = "verification"
        description = "Runs the TestLib binding contract scenarios on desktop and checks the browser apps with WebAssembly."
        dependsOn(exampleLaunchTasks("TestLib"))
        dependsOn("verifyIsolatedJNativeStatic", "verifyIsolatedJNativeShared")
    }
    tasks.register("verifyNativeLibraryDependencies") {
        group = "verification"
        dependsOn(exampleLaunchTasks("SharedLib"))
        dependsOn("verifyExtensionBinaries", "verifySharedLibJNativeShared",
            ":examples:SharedLib:app:platform:desktop:ffm:verifyWrongCoreAbiSdk")
    }
    tasks.register("verifyTwoLibraries") {
        group = "verification"
        dependsOn("verifySharedLibJNativeStatic")
    }

    fun verifyLibraryHeadings(example: String) = tasks.register("verify${example}BindingHeadings") {
        val builder = project(":examples:$example:lib:builder")
        val sources = builder.tasks.withType(Jar::class.java).matching {
            it.name.endsWith("_sources_jar") && it.name != "api_sources_jar"
        }
        dependsOn(sources)
        doLast {
            val bindings = builder.extensions.getByType<JParserExtension>().sdk().plan().bindings()
            LibraryBindings.verify(builder.layout.buildDirectory.dir("generated/jparser").get().asFile,
                sources.map { it.archiveFile.get().asFile }, bindings.sources())
        }
    }
    val manualHeadings = verifyLibraryHeadings("ManualLib")
    val testHeadings = verifyLibraryHeadings("TestLib")

    tasks.register("verifyBaseMethodOverrides") {
        group = "verification"
        dependsOn("verifyBindingsWithoutIdl", manualHeadings)
    }

    tasks.register("verifyBindingHeadings") {
        group = "verification"
        dependsOn(testHeadings, manualHeadings, "verifyGameBindingHeadings")
    }

    tasks.register("verifyJParser") {
        group = "verification"
        dependsOn("verifyCombinedNatives", "verifyPublishedNativePackaging", ":build", "verifyStandaloneBuilder", "verifySnapshotConsumer", "verifyConsumerPackaging", "verifyBindingHeadings", "verifyBaseMethodOverrides",
            "verifyNativeLibraryDependencies", "verifyBindingContracts", "verifyDesktopCppIntegration")
        dependsOn(verifyExamples)
    }

    for (sample in exampleGames) {
        val launcher = sample.project("app:platform:android:jni")
        val cpp = sample.project("app:platform:android:cpp")
        val abi = providers.gradleProperty("androidAbi").getOrElse("x86_64")
        val jniTarget = providers.gradleProperty("jniVariant").map { if (it == "release") abi else "$abi-$it" }.getOrElse(abi)
        val apkDirectory = launcher.layout.buildDirectory.dir("outputs/apk/${jniTarget.replace('-', '_')}/debug")
        cpp.tasks.register<JavaExec>("checkBinaries") {
            group = "verification"
            dependsOn("buildJNativeStatic", launcher.path + ":assembleDebug")
            classpath = checks.toolClasspath(project)
            mainClass.set("demo.tools.AndroidBinaryCheck")
            args(sample.name, abi, cpp.layout.buildDirectory.file("$abi/artifact.txt").get().asFile, apkDirectory.get().asFile)
        }
        launcher.tasks.register<JavaExec>("checkGame") {
            group = "verification"
            dependsOn("assembleDebug")
            classpath = checks.toolClasspath(project)
            mainClass.set("demo.tools.AndroidCheck")
            args(sample.name, abi, apkDirectory.get().asFile)
        }
    }
}
