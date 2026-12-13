val exampleGames = project(":examples").childProjects.values.filter { "app" in it.childProjects }

fun exampleLaunchTasks(example: String): List<String> {
    val platforms = ":examples:$example:app:platform"
    return listOf(
        "$platforms:desktop:jni:checkGame", "$platforms:desktop:ffm:checkGame",
        "$platforms:web:js:checkGame", "$platforms:web:wasm:checkGame"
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
    description = "Checks TestLib's console result on JNI, FFM, Emscripten JavaScript and WebAssembly."
    dependsOn(exampleLaunchTasks("TestLib"))
}

val verifyExamples = tasks.register("verifyExamples") {
    dependsOn("verifyWebIdl")
    group = "verification"
    description = "Runs every desktop and web example and checks the console output for success and failure."
    dependsOn(exampleGames.flatMap { exampleLaunchTasks(it.name) })
    for (builder in project(":examples").subprojects.filter { it.name == "builder" }) {
        val web = "${builder.parent!!.path}:bindings:web"
        dependsOn("$web:jsJar", "$web:wasmJar")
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
    description = "Runs the TestLib binding contract scenarios on desktop and checks both native web runtimes."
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

tasks.register("verifyBaseMethodOverrides") {
    group = "verification"
    dependsOn("verifyBindingsWithoutIdl", ":examples:ManualLib:lib:builder:verifyBindingHeadings")
}

tasks.register("verifyBindingHeadings") {
    group = "verification"
    dependsOn(":examples:TestLib:lib:builder:verifyBindingHeadings", ":examples:ManualLib:lib:builder:verifyBindingHeadings",
        "verifyGameBindingHeadings")
}

tasks.register("verifyJParser2") {
    group = "verification"
    dependsOn("verifyCombinedNatives", "verifyPublishedNativePackaging", ":build", "verifyStandaloneBuilder", "verifySnapshotConsumer", "verifyConsumerPackaging", "verifyBindingHeadings", "verifyBaseMethodOverrides",
        "verifyNativeLibraryDependencies", "verifyBindingContracts", "verifyDesktopCppIntegration")
    dependsOn(verifyExamples)
}

tasks.register("verifyGradleLayout") {
    group = "verification"
    description = "Checks the checkout's Gradle roots, leaf module scripts, Kotlin DSL and wrapper."
    val (leaves, parents) = rootProject.subprojects.partition { it.childProjects.isEmpty() }
    val parentDirectories = parents.map { it.projectDir }.toSet()
    val parentSourceDirectories = (parentDirectories + rootDir).map { it.resolve("src") }
    val allowedBuildFiles = leaves.map { it.projectDir.resolve("build.gradle.kts") }.toSet() +
        rootProject.buildFile + rootProject.file("buildSrc/build.gradle.kts")
    val scripts = rootProject.fileTree(rootDir) {
        include("**/*.gradle.kts", "**/*.gradle", "**/*.groovy", "**/*.gvy", "**/*.gy", "**/*.gsh", "**/libs.versions.toml",
            "**/gradlew", "**/gradlew.bat", "**/gradle-wrapper.properties")
        exclude("**/build/**", "**/.gradle/**", "**/.kotlin/**", "**/.git/**", "**/.idea/**")
    }
    val libraryModules = listOf("base", "builder", "core", "bindings:jni", "bindings:ffm", "bindings:web", "bindings:cpp")
    val libraryPaths = project(":examples").subprojects.filter { it.name == "builder" }.flatMap { builder ->
        libraryModules.map { "${builder.parent!!.path}:$it" }
    }
    val libraryPlatforms = project(":examples").subprojects.filter { it.name == "builder" }.map { it.parent!!.file("platform") }
    val launcherPaths = exampleGames.flatMap { example ->
        listOf("desktop:ffm", "desktop:jni", "web:js", "web:wasm").map { "${example.path}:app:platform:$it" }
    }
    val required = (libraryPaths + launcherPaths).associateWith { rootProject.project(it).buildFile }
    val repeatedNames = project(":examples").subprojects.filter { module ->
        val ancestors = module.path.split(':').dropLast(1)
        module.name.split('-', '_').any { word -> ancestors.any { it.equals(word, ignoreCase = true) } }
    }.map { it.path }.sorted()
    val exampleTests = files(project(":examples").allprojects.map { module ->
        module.fileTree("src") { include("test/**", "testFixtures/**") }
    })
    val kotlinApplicationSources = files(rootProject.subprojects.filter {
        it.path.startsWith(":jParser:") || it.path.startsWith(":examples:")
    }.map { module ->
        module.fileTree("src") {
            include("**/*.kt", "**/*.kts")
            exclude("**/*.gradle.kts")
        }
    })
    inputs.files(scripts, required.values, exampleTests, kotlinApplicationSources)
    inputs.property("repeatedExampleNames", repeatedNames)
    doLast {
        val misplacedSources = parentSourceDirectories.filter { it.isDirectory }
        check(misplacedSources.isEmpty()) { "Only leaf modules may contain a src directory. Found ${misplacedSources.joinToString()}" }
        check(libraryPlatforms.none { it.exists() }) { "Library platform directories belong to the old layout: ${libraryPlatforms.filter { it.exists() }}" }
        check(kotlinApplicationSources.isEmpty) {
            "Generators, the SDK and examples use Java. Found Kotlin sources: ${kotlinApplicationSources.files}"
        }
        check(exampleTests.isEmpty) { "Exercise examples through their main launchers. Found example test sources: ${exampleTests.files}" }
        check(repeatedNames.isEmpty()) { "Example modules repeat a parent name: ${repeatedNames.joinToString()}" }
        for ((projectPath, script) in required) {
            val expected = rootDir.resolve(projectPath.drop(1).replace(':', '/')).resolve("build.gradle.kts")
            check(script.isFile && script == expected) { "$projectPath must use $expected" }
        }
        val (buildScripts, checkoutFiles) = scripts.files.partition { it.name.endsWith(".gradle.kts") && it.name != "settings.gradle.kts" }
        val misplaced = buildScripts.filter {
            it.parentFile in parentDirectories || (it.name == "build.gradle.kts" && it !in allowedBuildFiles)
        }.map { it.relativeTo(rootDir).invariantSeparatorsPath }.sorted()
        check(misplaced.isEmpty()) {
            "Only leaf modules below the checkout root may contain build scripts. Misplaced scripts:\n" + misplaced.joinToString("\n")
        }
        val paths = checkoutFiles.map { it.relativeTo(rootDir).invariantSeparatorsPath }.toSet()
        val expected = setOf("settings.gradle.kts", "gradlew", "gradlew.bat",
            "gradle/libs.versions.toml", "gradle/wrapper/gradle-wrapper.properties")
        check(paths == expected) { "Unexpected Gradle layout. Extra files ${paths - expected}, missing files ${expected - paths}" }
    }
}
