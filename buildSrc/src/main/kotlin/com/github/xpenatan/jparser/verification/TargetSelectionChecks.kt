package com.github.xpenatan.jparser.verification

import com.github.xpenatan.jparser.builder.Builder
import org.gradle.api.Project
import java.util.jar.JarFile

/** Exercise the installed plugin in an ordinary consumer, using only the requested binding leaves. */
internal fun Project.registerTargetSelectionChecks(builds: VerificationBuilds): Unit = with(builds) {
    val directory = qa.resolve("targets/lib")
    val packages = qa.resolve("targets/repository")
    val prepare = libraryWorkspace("prepareTargetSelection", directory, "manual", packages)
    val shared = exampleProject("manual").file("lib/builder/build.gradle.kts").readText().substringBefore("    jni {")
    tasks.register("verifyTargetSelection") {
        group = "verification"
        dependsOn(":prepareSnapshot", prepare)
        doLast {
            val os = if (windows) "windows" else if (mac) "macos" else "linux"
            val modules = mutableListOf(":base", ":builder", ":core")
            val generated = directory.resolve("builder/build/generated/jparser")
            val bindings = directory.resolve("bindings")
            val handwritten = bindings.resolve("jni/src/main/java/demo/manual/User.java")
            val adapters = listOf("jni", "ffm", "cpp", "teavm")
            fun verify(name: String, backend: String, scope: String, vararg tasks: String) {
                val module = ":bindings:$backend"
                if (module !in modules) modules.add(module)
                val settings = externalSettings("targets", modules, packages, sample = "manual")
                directory.resolve("settings.gradle.kts").writeText(settings)
                directory.resolve("builder/build.gradle.kts").writeText(shared + "    $scope\n}\n")
                val report = command(directory, gradleCommand(":builder:verifyBindingHeadings") +
                    listOf(":builder:tasks", "--all", "--console=plain") + tasks.toList())
                directory.parentFile.resolve("$name.log").writeText(report)
                check(directory.resolve("core/src/main/java/demo/manual/MathLibrary.java").isFile)
                for (adapter in adapters) {
                    val suffix = if (adapter == "teavm") "web" else adapter
                    val enabled = adapter == backend
                    check(generated.resolve(suffix).isDirectory == enabled) { "$name generated the wrong adapters for $adapter" }
                    check(bindings.resolve("$adapter/src/main/java/demo/manual/MathLibrary.java").isFile == enabled)
                    val title = suffix.replaceFirstChar(Char::uppercaseChar)
                    check(report.contains("publish${title}PublicationToStagingRepository") == enabled) {
                        "$name configured incorrect publications for $adapter"
                    }
                }
                if (backend == "teavm") {
                    for (format in listOf("js", "wasm")) {
                        val enabled = scope.contains("$format {")
                        check(generated.resolve("web/loaders/$format/manual.loader.js").isFile == enabled)
                        val archive = bindings.resolve("teavm/build/libs/manual-web-0.1.0-$format.jar")
                        check(archive.isFile == enabled) { "$name left incorrect native classifier $archive" }
                        if (enabled) JarFile(archive).use { jar ->
                            check(jar.manifest.mainAttributes.getValue("JParser-Classifier") == "manual-web:$format")
                            check((jar.getEntry("manual.wasm") != null) == (format == "wasm"))
                        }
                    }
                } else {
                    check(!report.contains("buildNativeWebJs"))
                    check(!report.contains("buildNativeWeb -"))
                }
                if (backend != "cpp") check(!report.contains("buildNativeWebStatic"))
                logger.lifecycle("ManualLib selective build $name pass")
            }

            // The first build does not even register another binding module.
            verify("only-jni", "jni", "jni { $os {} }", ":bindings:jni:desktopJar")
            handwritten.writeText("package demo.manual; class User {}\n")
            verify("only-ffm", "ffm", "ffm { $os {} }", ":bindings:ffm:desktopJar")
            check(handwritten.readText().contains("class User"))
            check(bindings.resolve("jni/build/libs").listFiles().orEmpty().none { it.name.startsWith("manual-jni-0.1.0-$os-") })
            verify("only-js", "teavm", "teavm { js {} }", ":bindings:teavm:jsJar")
            verify("only-wasm", "teavm", "teavm { wasm {} }", ":bindings:teavm:wasmJar")
            verify("both-formats", "teavm", "teavm { js {}\n        wasm {} }", ":bindings:teavm:jsJar", ":bindings:teavm:wasmJar")
            verify("only-cpp-web", "cpp", "cpp { web { staticLibrary() } }", ":bindings:cpp:webStaticJar")
            val cpp = bindings.resolve("cpp/build/libs/manual-cpp-0.1.0-web-static.jar")
            JarFile(cpp).use { jar ->
                for (entry in listOf("lib/libmanual.a", "link-options.txt", "include/math/math.h", "META-INF/jparser/recipes/manual.json"))
                    check(jar.getEntry(entry) != null) { "$cpp is missing $entry" }
            }
            check(bindings.resolve("teavm/build/libs").listFiles().orEmpty().none {
                it.name == "manual-web-0.1.0-js.jar" || it.name == "manual-web-0.1.0-wasm.jar"
            })

            val sdk = Builder.library(directory.resolve("builder"), "manual", "demo.manual", "math/math.h")
                .cpp { it.web { options -> options.sharedLibrary() } }
            val invalid = runCatching { sdk.plan() }.exceptionOrNull()
            check(invalid is IllegalArgumentException && "cpp.web" in invalid.message.orEmpty())
            directory.resolve("builder/build.gradle.kts").writeText(shared + "    cpp { web { sharedLibrary() } }\n}\n")
            val error = runCatching { command(directory, gradleCommand(":builder:describeBindings")) }.exceptionOrNull()
            check(error is IllegalStateException && invalid.message!! in error.message.orEmpty()) {
                "Gradle did not report the SDK error '${invalid.message}'. Received $error"
            }
            logger.lifecycle("Invalid cpp.web selection reported the same error through Gradle and Java")
        }
    }
}
