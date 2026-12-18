import com.github.xpenatan.jparser.gradle.PrepareGameSdk

plugins { id("com.github.xpenatan.jParser.consumer") }

val gameCore = project(path.substringBeforeLast(":platform:") + ":core")
val nativeBuilder = sourceSets.create("nativeBuilder")

dependencies {
    implementation(project(gameCore.path))
    implementation("example.shared:writer-cpp:0.1.0")
    implementation("example.shared:reader-cpp:0.1.0")
    implementation("example.shared:label-cpp:0.1.0")
    add(nativeBuilder.implementationConfigurationName, project(":examples:tools:jnative"))
}

jParser {
    sourceSet.set("main")
    libraryLinkage.set(providers.gradleProperty("allStatic").map { emptyMap<String, String>() }
        .orElse(mapOf("label" to "shared")))
}

fun nativeApplication(linkage: String) {
    val mode = linkage.lowercase()
    val target = project.name
    val executable = if (jParser.hostPlatform.startsWith("windows")) "$target.exe" else target
    val work = layout.buildDirectory.dir("jnative/$mode")
    val dist = layout.buildDirectory.dir("dist/jnative-$mode")
    val compile = tasks.register<JavaExec>("buildJNative$linkage") {
        group = "application"
        val app = sourceSets.main.get().runtimeClasspath
        val prepare = tasks.named<PrepareGameSdk>("prepareJNative${linkage}Sdk")
        val bindings = prepare.flatMap { it.bindings }
        val sdk = prepare.flatMap { it.destination }
        classpath = nativeBuilder.runtimeClasspath
        mainClass.set("demo.tools.BuildNativeApp")
        inputs.files(app)
        inputs.dir(bindings)
        inputs.dir(sdk)
        outputs.file(work.map { it.file("native/release/$executable") })
        args("demo.game.CppMain", target)
        argumentProviders.add(CommandLineArgumentProvider {
            listOf(work.get().asFile.path, bindings.get().asFile.path, sdk.get().asFile.path, app.asPath)
        })
    }
    val install = tasks.register<Sync>("installJNative$linkage") {
        group = "application"
        from(compile)
        val sdk = tasks.named<PrepareGameSdk>("prepareJNative${linkage}Sdk")
        from(sdk.flatMap { it.destination.dir("runtime") })
        into(dist)
    }
    tasks.register<Exec>("runJNative$linkage") {
        group = "application"
        dependsOn(install)
        workingDir(dist)
        commandLine(dist.get().file(executable).asFile)
    }
}

nativeApplication("Static")
nativeApplication("Shared")
