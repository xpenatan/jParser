package com.github.xpenatan.jparser.verification

import java.io.File
import org.gradle.api.Project
import org.gradle.api.tasks.Exec
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.Sync
import org.gradle.kotlin.dsl.register

/** Build-only support for running the real example modules against locally staged publications. */
class VerificationBuilds(private val plugin: Project) {
    val checkout = plugin.rootDir
    val output = plugin.rootProject.layout.buildDirectory.get().asFile
    val qa = output.resolve("qa")
    val toolsRepo = output.resolve("snapshot-deploy")
    val exampleRepo = output.resolve("testlib-repo")
    val snapshot = plugin.version.toString()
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

    val tools = plugin.evaluationDependsOn(":checks")
    // Resolve the checks project from the task owner so parallel launches use the correct Gradle project lock.
    fun toolClasspath(owner: Project) = owner.configurations.detachedConfiguration(
        owner.dependencies.project(mapOf("path" to tools.path, "configuration" to "runtimeElements"))
    )
    val inputs = tools.file("src/main")
    val verificationBuild = tools.layout.buildDirectory.dir("native").get().asFile
    val publishedGame = qa.resolve("published/game")
    val sharedNativeGame = qa.resolve("native/shared-game")
    fun browserCheck(owner: Project, name: String, distribution: Any, target: String, directory: File) =
        owner.tasks.register<JavaExec>(name) {
            group = "verification"
            dependsOn(distribution)
            classpath = toolClasspath(owner)
            mainClass.set("demo.tools.BrowserCheck")
            args(target, directory)
            environment("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")
            val label = if (owner == plugin) name else owner.path.substringAfter(":examples:").substringBefore(':')
            doLast { logger.lifecycle("$label web:$target pass") }
        }

    val catalog = checkout.resolve("gradle/libs.versions.toml")
    val libraryId = "com.github.xpenatan.jParser"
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
        appendLine("        id(${literal(libraryId)}) version ${literal(snapshot)}")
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
            appendLine("    dependencySubstitution {")
            appendLine("        substitute(module(\"example.$sample:core\")).using(project(\":core\"))")
            appendLine("        substitute(module(\"example.$sample:$sample-cpp\")).using(project(\":bindings:cpp\"))")
            appendLine("    }")
            appendLine("}")
        }
    }

    fun exampleProject(sample: String): Project = when (sample) {
        "testlib" -> plugin.project(":examples:TestLib")
        "manual" -> plugin.project(":examples:ManualLib")
        "shared" -> plugin.project(":examples:SharedLib")
        else -> error("Unknown verification example $sample")
    }

    fun libraryWorkspace(task: String, directory: File, sample: String = "testlib", packages: File = exampleRepo, prebuilt: File? = null) =
        plugin.tasks.register<Sync>(task) {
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
            if (prebuilt != null) inputs.property("engine", prebuilt.invariantSeparatorsPath)
            into(directory)
            preserve {
                include("**/build/**", "**/.gradle/**", "**/.kotlin/**")
                exclude("**/src/main/java/**")
            }
            doLast {
                directory.resolve("settings.gradle.kts").writeText(settings)
                directory.resolve("build.gradle.kts").writeText(rootScript)
                if (prebuilt != null) directory.resolve("gradle.properties").writeText("testlibEngine=${prebuilt.invariantSeparatorsPath}\n")
            }
        }
    // Only isolated consumers use the staged Maven artifacts instead of the checkout's projects.
    val publishedModules = mutableMapOf<String, String>()

    fun gameWorkspace(task: String, directory: File, packages: File = exampleRepo, source: File? = null,
                      platforms: List<String> = listOf("desktop/jni", "desktop/cpp"), sample: String = "testlib",
                      includedLibrary: String? = source?.let { "${sample}Source" }) =
        plugin.tasks.register<Sync>(task) {
            val coordinates = publishedModules.toMap()
            inputs.property("publishedModules", coordinates)
            from(exampleProject(sample).file("app")) {
                filesMatching("**/build.gradle.kts") {
                    filter { line: String ->
                        Regex("""project\("(:examples:[^"]+)"(?:, configuration = "jparser(\w+)Elements")?\)""").replace(line) {
                            val (path, part) = it.destructured
                            if (part.isEmpty()) literal(coordinates.getValue(path))
                            else if (source == null) literal(coordinates.getValue("$path:${part.replaceFirstChar(Char::lowercaseChar)}"))
                            else {
                                val bundle = part.replaceFirstChar(Char::lowercaseChar)
                                val code = bundle.replace(Regex("([a-z])([A-Z])"), "$1_$2").lowercase()
                                """files("${source.invariantSeparatorsPath}/builder/build/jparser-source/$bundle/bundle.jar").builtBy(gradle.includedBuild("$includedLibrary").task(":builder:${code}_bundle"))"""
                            }
                        }
                    }
                }
                include("core/**")
                platforms.forEach { include("platform/$it/**") }
                exclude("**/build/**", "**/.gradle/**", "**/.kotlin/**")
            }
            val modules = listOf(":core") + platforms.map { ":platform:" + it.replace('/', ':') }
            from(catalog) { into("gradle") }
            val settings = externalSettings("$sample-game", modules, packages, source, sample)
            val rootScript = """
                import com.github.xpenatan.jparser.builder.Builder
                import com.github.xpenatan.jparser.builder.tool.LibraryBackend

                buildscript {
                    repositories {
                        maven { url = uri(${pathLiteral(toolsRepo)}) }
                        mavenCentral()
                    }
                    dependencies {
                        classpath("com.github.xpenatan.jParser:gen-build-tool:$snapshot")
                    }
                }
                // Staged Maven consumers choose their distribution explicitly.
                subprojects {
                    pluginManager.withPlugin("application") {
                        val runtime = configurations.getByName("runtimeClasspath")
                        val target = Attribute.of("com.github.xpenatan.jparser.target", String::class.java)
                        if (hasProperty("combined")) {
                            runtime.attributes.attribute(target, "bindings")
                            val api = configurations.getByName("compileClasspath").incoming.artifactView {
                                attributes.attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
                            }.files
                            val backend = LibraryBackend.valueOf(project.name.uppercase())
                            val host = Builder.hostPlatform()
                            fun input(artifact: String, part: String, task: String): FileCollection {
                                val sourceName = ${includedLibrary?.let(::literal) ?: "\"\""}
                                if (sourceName.isEmpty()) return configurations.detachedConfiguration(
                                    dependencies.create("example.testlib:testlib-" + artifact + ":0.1.0")
                                ).also { it.isTransitive = false }
                                val source = gradle.includedBuild(sourceName)
                                return files(source.projectDir.resolve("builder/build/jparser-source/" + part + "/bundle.jar"))
                                    .builtBy(source.task(":builder:" + task + "_bundle"))
                            }
                            val recipe = input("recipe", "recipe", "recipe")
                            val sdk = input("native-" + host + "-static", "nativeStatic", "native_static")
                            val archive = layout.buildDirectory.file("libs/game_native-runtime-" + host + ".jar")
                            val combined = tasks.register("combineForTest") {
                                inputs.files(api, recipe, sdk)
                                outputs.file(archive)
                                doLast {
                                    val game = Builder.game(api.files)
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
                                    val cmake = game.generateCombinedCMake("game_native", backend, recipe.files, sdk.files, temporaryDir.resolve("cmake"), link)
                                    game.buildCombinedNatives(cmake, temporaryDir.resolve("objects"), archive.get().asFile)
                                }
                            }
                            dependencies.add("runtimeOnly", files(combined))
                        } else if (${includedLibrary == null}) {
                            runtime.attributes.attribute(target, Builder.hostPlatform())
                        }
                    }
                }
            """.trimIndent()
            inputs.property("settings", settings)
            inputs.property("buildScript", rootScript)
            into(directory)
            preserve {
                include("core/build/**", "platform/**/build/**", "launchers/**/build/**", ".gradle/**", ".kotlin/**")
            }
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

    fun registerChecks() {
        plugin.registerExampleChecks(this)
        plugin.registerLauncherChecks(this)
        plugin.registerConsumerChecks(this)
        plugin.registerTargetSelectionChecks(this)
        plugin.registerSdkChecks(this)
        plugin.configureExampleProjects(this)
    }
}
