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

val abi = providers.gradleProperty("androidAbi").orElse("x86_64")
jParser {
    sourceSet.set("main")
    nativeTarget.set(abi.map { "android-$it" })
}

val work = layout.buildDirectory.dir(abi)
val buildJNativeStatic = tasks.register<JavaExec>("buildJNativeStatic") {
    group = "application"
    val app = sourceSets.main.get().runtimeClasspath
    val prepare = tasks.named<PrepareGameSdk>("prepareJNativeStaticSdk")
    val bindings = prepare.flatMap { it.bindings }
    val sdk = prepare.flatMap { it.destination }
    classpath = nativeBuilder.runtimeClasspath
    mainClass.set("demo.tools.BuildNativeApp")
    inputs.files(app)
    inputs.dir(bindings)
    inputs.dir(sdk)
    outputs.dir(work.map { it.dir("dist") })
    outputs.file(work.map { it.file("artifact.txt") })
    args("demo.game.SharedLibApp", "sharedlib")
    argumentProviders.add(CommandLineArgumentProvider {
        listOf(work.get().asFile.path, bindings.get().asFile.path, sdk.get().asFile.path, app.asPath)
    })
}

tasks.register<JavaExec>("runJNativeStatic") {
    group = "application"
    dependsOn(buildJNativeStatic)
    classpath = nativeBuilder.runtimeClasspath
    mainClass.set("demo.tools.RunNativeApp")
    args(jParser.nativeTarget.get(), work.get().file("artifact.txt").asFile)
}
