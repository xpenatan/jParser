import com.github.xpenatan.jparser.gradle.JParserExtension
import com.github.xpenatan.jparser.verification.VerificationBuilds
import java.nio.file.Files
import java.util.jar.JarFile
import org.apache.tools.ant.filters.ReplaceTokens
import org.gradle.api.attributes.Usage

plugins {
    `kotlin-dsl`
    `maven-publish`
    id("jparser-sdk")
}

tasks.register("verifyDesktopExamples") {
    group = "verification"
    description = "Run all three apps on JNI, FFM and statically and dynamically linked jNative executables."
    for (example in exampleGames) {
        val desktop = "${example.path}:app:platform:desktop"
        dependsOn("$desktop:jni:checkGame", "$desktop:ffm:checkGame",
            "$desktop:cpp:runJNativeStatic", "$desktop:cpp:runJNativeShared")
    }
}

val verification = sourceSets.create("verification")
// Resolve the published Java SDK independently of the Kotlin DSL plugin's classpath.
val standaloneRuntime = configurations.create("standaloneTools") {
    isCanBeConsumed = false
    attributes.attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
}
val standaloneSdk = sourceSets.create("standalone") {
    java.srcDir(rootProject.file("examples/TestLib/lib/builder/src/main/java"))
    compileClasspath = standaloneRuntime
    runtimeClasspath = output + standaloneRuntime
}
val nativeRuntime = configurations.create("nativeRuntime") { isCanBeConsumed = false }
val jvmRuntime = configurations.create("jvmRuntime") { isCanBeConsumed = false }
val webRuntime = configurations.create("webRuntime") { isCanBeConsumed = false }

tasks.named<JavaCompile>(verification.compileJavaTaskName) {
    options.release.set(25)
}
tasks.named<JavaCompile>(standaloneSdk.compileJavaTaskName) {
    dependsOn(":prepareSnapshot")
    options.release.set(25)
}

dependencies {
    add(verification.implementationConfigurationName, libs.playwright)
    standaloneRuntime("com.github.xpenatan.jParser:gen-build-tool:$version")
    standaloneRuntime(project(":examples:tools:jnative"))
    add(nativeRuntime.name, libs.jnative.interop)
    add(jvmRuntime.name, "com.github.xpenatan.jParser:jvm:$version")
    add(webRuntime.name, libs.teavm.jso)
    add(webRuntime.name, "com.github.xpenatan.jParser:loader-web:$version")
    add(webRuntime.name, libs.teavm.jso.apis)
    implementation(project(":jParser:gen:gen-build-tool"))
    // Existing launcher build scripts use NativeLibraries.platform() from the plugin classpath.
    runtimeOnly(project(":jParser:runtime:core"))
}

tasks.register<JavaExec>("installChromium") {
    group = "verification"
    classpath = verification.runtimeClasspath
    mainClass.set("com.microsoft.playwright.CLI")
    args("install", "chromium")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin.compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)

tasks.processResources {
    val metadata = mapOf("version" to project.version.toString(), "teavm" to libs.versions.teavm.get(), "jnative" to libs.versions.jnative.get())
    inputs.properties(metadata)
    filesMatching("**/version.properties") { filter<ReplaceTokens>("tokens" to metadata) }
}

val exampleGames = project(":examples").childProjects.values.filter { "app" in it.childProjects }

fun platformExamples(name: String, descriptionText: String, vararg tasksToRun: String) {
    tasks.register(name) {
        group = "verification"
        description = descriptionText
        for (sample in exampleGames) {
            dependsOn(tasksToRun.map { "${sample.path}:app:platform:$it" })
        }
    }
}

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
    description = "Checks TestLib's console result on JNI, FFM, Emscripten JavaScript and WebAssembly."
    dependsOn(exampleLaunchTasks("TestLib"))
}

val verifyExamples = tasks.register("verifyExamples") {
    dependsOn("verifyWebIdl")
    group = "verification"
    description = "Runs every desktop and web example and checks the console output for success and failure."
    dependsOn(exampleGames.flatMap { exampleLaunchTasks(it.name) })
    for (example in exampleGames) {
        val cpp = "${example.path}:app:platform:desktop:cpp"
        dependsOn("$cpp:runJNativeStatic", "$cpp:runJNativeShared")
    }
    for (builder in project(":examples").subprojects.filter { it.name == "builder" }) {
        val web = "${builder.parent!!.path}:bindings:teavm"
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
    val libraryModules = listOf("base", "builder", "core", "bindings:jni", "bindings:ffm", "bindings:teavm", "bindings:cpp")
    val libraryPaths = project(":examples").subprojects.filter { it.name == "builder" }.flatMap { builder ->
        libraryModules.map { "${builder.parent!!.path}:$it" }
    }
    val libraryPlatforms = project(":examples").subprojects.filter { it.name == "builder" }.map { it.parent!!.file("platform") }
    val launcherPaths = exampleGames.flatMap { example ->
        listOf("desktop:ffm", "desktop:jni", "desktop:cpp", "android:cpp", "android:jni", "ios:cpp", "web:cpp", "web:js", "web:wasm").map { "${example.path}:app:platform:$it" }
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
        val missing = allowedBuildFiles - buildScripts
        check(missing.isEmpty()) { "Missing module build scripts: ${missing.joinToString()}" }
        val pluginSources = setOf(rootDir.resolve("buildSrc/src/main/kotlin"), rootDir.resolve("gradle-plugin/src/main/kotlin"))
        val misplaced = buildScripts.filter {
            it !in allowedBuildFiles && (it.name == "build.gradle.kts" || it.parentFile !in pluginSources)
        }.map { it.relativeTo(rootDir).invariantSeparatorsPath }.sorted()
        check(misplaced.isEmpty()) {
            "Use one build.gradle.kts per module. Unexpected scripts:\n" + misplaced.joinToString("\n")
        }
        val paths = checkoutFiles.map { it.relativeTo(rootDir).invariantSeparatorsPath }.toSet()
        val expected = setOf("settings.gradle.kts", "gradlew", "gradlew.bat",
            "gradle/libs.versions.toml", "gradle/wrapper/gradle-wrapper.properties")
        check(paths == expected) { "Unexpected Gradle layout. Extra files ${paths - expected}, missing files ${expected - paths}" }
    }
}

for (sample in exampleGames) {
    val launcher = sample.project("app:platform:android:jni")
    val cpp = sample.project("app:platform:android:cpp")
    val abi = providers.gradleProperty("androidAbi").getOrElse("x86_64")
    val apkDirectory = launcher.layout.buildDirectory.dir("outputs/apk/${abi.replace('-', '_')}/debug")
    cpp.tasks.register<JavaExec>("checkBinaries") {
        group = "verification"
        dependsOn("buildJNativeStatic", launcher.path + ":assembleDebug")
        classpath = verification.runtimeClasspath
        mainClass.set("demo.tools.AndroidBinaryCheck")
        args(sample.name, abi, cpp.layout.buildDirectory.file("android-$abi/artifact.txt").get().asFile, apkDirectory.get().asFile)
    }
    launcher.tasks.register<JavaExec>("checkGame") {
        group = "verification"
        dependsOn("assembleDebug")
        classpath = verification.runtimeClasspath
        mainClass.set("demo.tools.AndroidCheck")
        args(sample.name, abi, apkDirectory.get().asFile)
    }
}

val checks = VerificationBuilds(project)
checks.registerChecks()
val standalone = checks.qa.resolve("standalone-testlib/lib/builder")
val standaloneInputs = tasks.register<Sync>("prepareStandaloneBuilder") {
    val sample = project(":examples:TestLib")
    from(sample.file("lib/builder/src/main/cpp")) { into("src/main/cpp") }
    from(sample.file("app/core/src/main/java")) { into("game-src/core") }
    for (backend in listOf("jni", "ffm", "cpp")) {
        from(sample.file("app/platform/desktop/$backend/src/main/java")) { into("game-src/desktop/$backend") }
    }
    from("src/standalone/loader") { into("game-src/loader") }
    into(standalone)
    preserve { include("build/**") }
}
val standaloneLibrary = tasks.register<JavaExec>("buildStandaloneLibrary") {
    dependsOn(standaloneInputs, ":prepareSnapshot")
    workingDir(standalone)
    classpath = standaloneSdk.runtimeClasspath
    mainClass.set("demo.testlib.build.BuildLib")
    doFirst { standalone.resolve("../bindings/teavm").mkdirs() }
}

val prebuiltBuilder = checks.qa.resolve("prebuilt/standalone/lib/builder")
val prebuiltInput = tasks.register<Sync>("prepareStandalonePrebuilt") {
    from(rootProject.file("examples/TestLib/lib/builder/src/main/cpp")) { include("TestLib.idl") }
    into(prebuiltBuilder.resolve("src/main/cpp"))
}
val standalonePrebuilt = tasks.register<JavaExec>("verifyStandalonePrebuilt") {
    group = "verification"
    dependsOn(prebuiltInput, "installPrebuiltTestLibEngine", ":prepareSnapshot")
    workingDir(prebuiltBuilder)
    classpath = standaloneSdk.runtimeClasspath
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
    classpath = standaloneSdk.runtimeClasspath
    mainClass.set("demo.game.StandaloneAdapters")
    argumentProviders.add(CommandLineArgumentProvider { listOf(jvmRuntime.asPath, webRuntime.asPath, nativeRuntime.asPath) })
}
val standaloneGame = tasks.register<JavaExec>("runStandaloneBuilderGame") {
    dependsOn(standaloneAdapters)
    workingDir(standalone)
    classpath = standaloneSdk.runtimeClasspath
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
    val archives = listOf("jni:desktopJar", "ffm:desktopJar", "cpp:staticSdkJar", "teavm:jsJar", "teavm:wasmJar")
        .map { ":examples:TestLib:lib:bindings:$it" }
    dependsOn(standaloneGame, library.path + ":generateBindings", "verifyPublishedGamePlugin", archives)
    doLast {
        val output = standalone.resolve("build/standalone")
        val expectedPlan = library.extensions.getByType<JParserExtension>().sdk().plan().describe()
        val actualPlan = output.resolve("plan.txt").readLines()
        check(expectedPlan == actualPlan) {
            "Different library plans. Gradle only ${expectedPlan - actualPlan}. Java only ${actualPlan - expectedPlan}"
        }
        logger.lifecycle("Matched Gradle and Java library plans for 15 targets and 18 selections")
        fun archive(file: File) = JarFile(file).use { jar ->
            val entries = jar.entries().asSequence().filterNot { it.isDirectory }.map { it.name }.sorted().toList()
            entries to jar.manifest.mainAttributes
        }
        for (path in archives) {
            val pluginJar = (tasks.getByPath(path) as Jar).archiveFile.get().asFile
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
        for (module in listOf("core", "bindings/jni", "bindings/ffm", "bindings/teavm", "bindings/cpp")) {
            val sources = "../$module/src/main/java"
            compare(library.projectDir.resolve(sources), standalone.resolve(sources))
        }
        compare(checks.publishedGame.resolve("platform/desktop/cpp/build/generated/jparser/jnative"), standalone.resolve("build/game/bindings"))
    }
}

val stagingRepository = providers.environmentVariable("TESTLIB_REPOSITORY").orElse(checks.exampleRepo.absolutePath)
// In the checkout the examples consume the same coordinates as a standalone game, built from local sources.
val exampleModules = project(":examples").subprojects.filter { it.childProjects.isEmpty() }
configure(exampleModules) {
    group = path.removePrefix(":").replace(':', '.')
    version = "0.1.0"
    pluginManager.withPlugin("base") {
        val moduleClean = tasks.named("clean")
        rootProject.tasks.named("clean") { dependsOn(moduleClean) }
    }
    pluginManager.withPlugin("com.github.xpenatan.jParser") {
        extensions.configure<PublishingExtension> {
            repositories.maven {
                name = "staging"
                url = uri(stagingRepository.get())
            }
        }
    }
}

val libraries = exampleModules.filter { it.name == "builder" }.map { evaluationDependsOn(it.path) }.flatMap { builder ->
    val binding = builder.extensions.getByType<JParserExtension>()
    val core = binding.libraryModule(binding.moduleCoreSuffix.get())
    builder.extensions.getByType<PublishingExtension>().publications.withType<MavenPublication>().map {
        val backend = com.github.xpenatan.jparser.builder.tool.LibraryBackend.values().find { backend -> backend.directory == it.name }
        it to when {
            backend != null -> binding.adapterModule(backend).path
            it.name == "api" -> core.path
            else -> builder.path
        }
    }
}
configure(exampleModules) {
    configurations.configureEach {
        resolutionStrategy.dependencySubstitution {
            substitute(module("com.github.xpenatan.jParser:gen-build-tool:${rootProject.version}"))
                .using(project(":jParser:gen:gen-build-tool"))
            substitute(module("com.github.xpenatan.jParser:jvm:${rootProject.version}"))
                .using(project(":jParser:runtime:core"))
            substitute(module("com.github.xpenatan.jParser:loader-core:${rootProject.version}"))
                .using(project(":jParser:loader:loader-core"))
            substitute(module("com.github.xpenatan.jParser:loader-web:${rootProject.version}"))
                .using(project(":jParser:loader:loader-web"))
            for ((publication, path) in libraries) {
                val coordinate = "${publication.groupId}:${publication.artifactId}"
                val owner = project(path)
                val target = if (!path.endsWith(":builder")) owner else variant(owner) {
                    capabilities { requireCapability(coordinate) }
                }
                substitute(module("$coordinate:${publication.version}")).using(target)
            }
        }
    }
}

for (name in listOf("verifyExamples", "verifyWebIdl", "verifyJParser2", "verifyDesktopExamples", "buildAndroidExamples", "verifyAndroidExamples", "buildIosExamples", "verifyIosExamples", "verifyBrowserExamples")) {
    val check = tasks.named(name)
    rootProject.tasks.register(name) {
        group = "verification"
        dependsOn(check)
    }
}
