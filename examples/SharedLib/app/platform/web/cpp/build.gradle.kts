import com.github.xpenatan.jparser.builder.cmake.EmscriptenToolchain
import com.github.xpenatan.jparser.gradle.PrepareGameSdk

plugins { id("com.github.xpenatan.jParser.consumer") }

val gameCore = project(path.substringBeforeLast(":platform:") + ":core")
val buildProgram = file("src/main/java/demo/web/BuildSharedLibApp.java")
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
    nativeTarget.set("web")
}

val work = layout.buildDirectory.dir(jParser.nativeTarget)
val buildJNativeStatic = tasks.register<JavaExec>("buildJNativeStatic") {
    group = "application"
    val app = sourceSets.main.get().runtimeClasspath
    val prepare = tasks.named<PrepareGameSdk>("prepareJNativeWebStaticSdk")
    val bindings = prepare.flatMap { it.bindings }
    val sdk = prepare.flatMap { it.destination }
    classpath = nativeCompiler
    mainClass.set(buildProgram.absolutePath)
    inputs.file(buildProgram)
    doFirst { environment(EmscriptenToolchain.environmentForBuild()) }
    inputs.files(app)
    inputs.dir(bindings)
    inputs.dir(sdk)
    outputs.dir(work.map { it.dir("dist") })
    outputs.file(work.map { it.file("artifact.txt") })
    args("index")
    argumentProviders.add(CommandLineArgumentProvider {
        listOf(work.get().asFile.path, bindings.get().asFile.path, sdk.get().asFile.path, app.asPath)
    })
}

tasks.register<Sync>("assembleWeb") {
    group = "application"
    dependsOn(buildJNativeStatic)
    from(work.map { it.dir("dist") }) { include("index.js", "index.wasm") }
    from("src/main/resources")
    into(layout.buildDirectory.dir("dist/run"))
}
