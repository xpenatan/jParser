import com.github.xpenatan.jparser.gradle.PrepareGameSdk
import java.time.Duration
import java.util.UUID

plugins { id("com.github.xpenatan.jParser.consumer") }

val gameCore = project(path.substringBeforeLast(":platform:") + ":core")
val buildProgram = file("src/main/java/demo/android/BuildSharedLibApp.java")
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

val abi = providers.gradleProperty("androidAbi").orElse("x86_64")
jParser {
    sourceSet.set("main")
    nativeTarget.set(abi.map { "android-$it" })
}

val appName = "sharedlib"
val work = layout.buildDirectory.dir(abi)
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

val adb = providers.environmentVariable("ANDROID_HOME").orElse(providers.environmentVariable("ANDROID_SDK_ROOT"))
    .map { File(it, "platform-tools/" + if (File.separatorChar == '\\') "adb.exe" else "adb").path }.orElse("adb")
val remote = "/data/local/tmp/$appName-${UUID.randomUUID()}"
val push = tasks.register<Exec>("pushJNativeStatic") {
    dependsOn(buildJNativeStatic)
    commandLine(adb.get(), "push", work.get().file("dist/$appName").asFile, remote)
    timeout.set(Duration.ofMinutes(2))
}

tasks.register<Exec>("runJNativeStatic") {
    group = "application"
    dependsOn(push)
    commandLine(adb.get(), "shell", "trap 'rm -f $remote' EXIT; chmod 700 $remote && $remote")
    timeout.set(Duration.ofMinutes(2))
}
