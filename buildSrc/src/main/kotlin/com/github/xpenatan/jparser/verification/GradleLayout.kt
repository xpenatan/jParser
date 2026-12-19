package com.github.xpenatan.jparser.verification

import org.gradle.api.Project
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.kotlin.dsl.getByType

internal fun Project.registerGradleLayoutCheck(exampleGames: List<Project>) {
    val verifyLayout = tasks.register("verifyGradleLayout") {
        group = "verification"
        description = "Checks the checkout's Gradle roots, leaf module scripts, Kotlin DSL and wrapper."
        val (leaves, parents) = rootProject.subprojects.partition { it.childProjects.isEmpty() }
        val parentDirectories = parents.map { it.projectDir }.toSet()
        val parentSourceDirectories = (parentDirectories + rootDir).map { it.resolve("src") }
        val allowedBuildFiles = leaves.map { it.projectDir.resolve("build.gradle.kts") }.toSet() +
            rootProject.buildFile + rootProject.file("buildSrc/build.gradle.kts")
        val pluginSources = projectDir.resolve("src")
        val checks = project(":checks")
        val foreignRoots = checks.extensions.getByType<SourceSetContainer>()
            .flatMap { it.java.srcDirs }
            .filterNot { it.canonicalFile.startsWith(checks.projectDir.canonicalFile) }
        val buildDirectories = rootProject.subprojects.map { it.projectDir.relativeTo(rootDir).invariantSeparatorsPath + "/build/**" }
        val scripts = rootProject.fileTree(rootDir) {
            include("**/*.gradle.kts", "**/src/**/*.kts", "**/*.gradle", "**/*.groovy", "**/*.gvy", "**/*.gy", "**/*.gsh", "**/libs.versions.toml",
                "**/gradlew", "**/gradlew.bat", "**/gradle-wrapper.properties")
            exclude(buildDirectories)
            exclude("build/**", "buildSrc/build/**", "**/.gradle/**", "**/.kotlin/**", "**/.git/**", "**/.idea/**")
        }
        val libraryModules = listOf("base", "builder", "core", "bindings:jni", "bindings:ffm", "bindings:web", "bindings:cpp")
        val builders = project(":examples").subprojects.filter { it.name == "builder" }
        val libraryPaths = builders.flatMap { builder ->
            libraryModules.map { "${builder.parent!!.path}:$it" }
        }
        // Binding modules own classifier JARs. Native compilation stays in the builder.
        val bindingTasks = libraryPaths.filter { ":bindings:" in it }.associateWith { path ->
            val core = rootProject.project(path.substringBefore(":bindings:") + ":core")
            val binding = rootProject.project(path)
            val script = binding.buildFile.readText()
            check("tasks.register<Jar>" in script && "archiveClassifier.set(" in script && "com.github.xpenatan.jParser" !in script) {
                "$path must declare its native classifier packaging in its own build script"
            }
            binding.tasks.names - core.tasks.names - binding.tasks.withType(org.gradle.api.tasks.bundling.Jar::class.java).names
        }.filterValues { it.isNotEmpty() }
        val sharedTasks = builders.flatMap { builder ->
            builder.tasks.names.filter { it.startsWith("shared_") }.map { "${builder.path}:$it" }
        }
        val libraryPlatforms = builders.map { it.parent!!.file("platform") }
        val launcherPaths = exampleGames.flatMap { example ->
            listOf("desktop:ffm", "desktop:jni", "desktop:cpp", "android:cpp", "android:jni", "ios:cpp", "web:cpp", "web:js", "web:wasm").map { "${example.path}:app:platform:$it" }
        }
        for (path in launcherPaths) {
            val launcher = rootProject.project(path)
            check(!launcher.plugins.hasPlugin("com.github.xpenatan.jParser") && launcher.extensions.findByName("jParser") == null) {
                "$path must not apply the jParser plugin"
            }
        }
        val corePaths = exampleGames.map { "${it.path}:app:core" }
        val required = (libraryPaths + corePaths + launcherPaths).associateWith { rootProject.project(it).buildFile }
        val repeatedNames = project(":examples").subprojects.filter { module ->
            val ancestors = module.path.split(':').dropLast(1)
            module.name.split('-', '_').any { word -> ancestors.any { it.equals(word, ignoreCase = true) } }
        }.map { it.path }.sorted()
        val exampleTests = files(project(":examples").allprojects.map { module ->
            module.fileTree("src") { include("test/**", "testFixtures/**") }
        })
        val misplacedAppJava = files(exampleGames.flatMap { example ->
            example.project("app").subprojects.map { module ->
                module.fileTree("src") {
                    include("**/*.java")
                    exclude("main/java/**")
                }
            }
        })
        val kotlinApplicationSources = files(rootProject.subprojects.filter {
            it.path.startsWith(":jParser:") || it.path.startsWith(":examples:") || it.path == ":checks"
        }.map { module ->
            module.fileTree("src") {
                include("**/*.kt", "**/*.kts")
            }
        })
        inputs.files(scripts, required.values, exampleTests, misplacedAppJava, kotlinApplicationSources)
        inputs.property("repeatedExampleNames", repeatedNames)
        doLast {
            check(foreignRoots.isEmpty()) { ":checks must own its Java source roots. Found $foreignRoots" }
            val pluginRoots = pluginSources.listFiles().orEmpty().map { it.name }
            check(pluginRoots == listOf("main") && pluginSources.resolve("main").isDirectory) {
                "gradle-plugin/src must contain only main. Found ${pluginRoots.sorted()}"
            }
            val misplacedSources = parentSourceDirectories.filter { it.isDirectory }
            check(misplacedSources.isEmpty()) { "Only leaf modules may contain a src directory. Found ${misplacedSources.joinToString()}" }
            check(libraryPlatforms.none { it.exists() }) { "Use app/platform for launchers and bindings for library adapters. Unexpected directories: ${libraryPlatforms.filter { it.exists() }}" }
            check(misplacedAppJava.isEmpty) {
                "Keep all app Java sources in src/main/java. Found ${misplacedAppJava.files}"
            }
            check(kotlinApplicationSources.isEmpty) {
                "Generators, the SDK, checks and examples use Java. Found Kotlin sources: ${kotlinApplicationSources.files}"
            }
            check(exampleTests.isEmpty) { "Exercise examples through their main launchers. Found example test sources: ${exampleTests.files}" }
            check(repeatedNames.isEmpty()) { "Example modules repeat a parent name: ${repeatedNames.joinToString()}" }
            check(bindingTasks.isEmpty()) { "Only classifier JAR tasks belong alongside the Java lifecycle. Found $bindingTasks" }
            check(sharedTasks.isEmpty()) { "The shared block only supplies defaults. Found $sharedTasks" }
            for ((projectPath, script) in required) {
                val expected = rootDir.resolve(projectPath.drop(1).replace(':', '/')).resolve("build.gradle.kts")
                check(script.isFile && script == expected) { "$projectPath must use $expected" }
            }
            val (buildScripts, checkoutFiles) = scripts.files.partition { it.name.endsWith(".gradle.kts") && it.name != "settings.gradle.kts" }
            val missing = allowedBuildFiles - buildScripts
            check(missing.isEmpty()) { "Missing module build scripts: ${missing.joinToString()}" }
            val misplaced = (buildScripts - allowedBuildFiles).map { it.relativeTo(rootDir).invariantSeparatorsPath }.sorted()
            check(misplaced.isEmpty()) {
                "Use one build.gradle.kts per module. Unexpected scripts:\n" + misplaced.joinToString("\n")
            }
            val paths = checkoutFiles.map { it.relativeTo(rootDir).invariantSeparatorsPath }.toSet()
            val expected = setOf("settings.gradle.kts", "gradlew", "gradlew.bat",
                "gradle/libs.versions.toml", "gradle/wrapper/gradle-wrapper.properties")
            check(paths == expected) { "Unexpected Gradle layout. Extra files ${paths - expected}, missing files ${expected - paths}" }
        }
    }
    tasks.named("check") { dependsOn(verifyLayout) }
}
