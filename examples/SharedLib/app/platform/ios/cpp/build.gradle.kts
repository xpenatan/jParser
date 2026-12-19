import com.github.xpenatan.jparser.gradle.PrepareGameSdk
import java.time.Duration

plugins { id("com.github.xpenatan.jParser.consumer") }

val gameCore = project(path.substringBeforeLast(":platform:") + ":core")
val buildProgram = file("src/main/java/demo/ios/BuildSharedLibApp.java")
val nativeCompiler = configurations.create("nativeCompiler") { isCanBeConsumed = false }

configurations.compileOnly { extendsFrom(nativeCompiler) }
tasks.compileJava { exclude { it.file == buildProgram } }

dependencies {
    implementation(project(gameCore.path))
    implementation("example.shared:writer-cpp:0.1.0")
    implementation("example.shared:reader-cpp:0.1.0")
    implementation("example.shared:label-cpp:0.1.0")
    nativeCompiler(libs.jnative.core)
}

jParser {
    sourceSet.set("main")
    nativeTarget.set(providers.gradleProperty("iosTarget").orElse("ios-simulator-arm64"))
}

val appName = "sharedlib"
val work = layout.buildDirectory.dir(jParser.nativeTarget)
val buildJNativeStatic = tasks.register<JavaExec>("buildJNativeStatic") {
    group = "application"
    val app = sourceSets.main.get().runtimeClasspath
    val prepare = tasks.named<PrepareGameSdk>("prepareJNativeStaticSdk")
    val bindings = prepare.flatMap { it.bindings }
    val sdk = prepare.flatMap { it.destination }
    classpath = nativeCompiler
    mainClass.set(buildProgram.absolutePath)
    inputs.file(buildProgram)
    inputs.files(app)
    inputs.dir(bindings)
    inputs.dir(sdk)
    outputs.dir(work.map { it.dir("dist") })
    outputs.file(work.map { it.file("artifact.txt") })
    args(appName)
    argumentProviders.add(CommandLineArgumentProvider {
        listOf(work.get().asFile.path, bindings.get().asFile.path, sdk.get().asFile.path, app.asPath)
    })
}

tasks.register<Exec>("runJNativeStatic") {
    group = "application"
    dependsOn(buildJNativeStatic)
    val target = jParser.nativeTarget.get()
    val simulator = providers.environmentVariable("SIMULATOR_UDID").getOrElse("booted")
    doFirst { require(target.startsWith("ios-simulator-")) { "Select an iOS simulator to run $target" } }
    commandLine("xcrun", "simctl", "spawn", simulator, work.get().file("dist/$appName").asFile)
    timeout.set(Duration.ofMinutes(2))
}
