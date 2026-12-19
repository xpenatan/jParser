import com.github.xpenatan.jparser.builder.Builder
import com.github.xpenatan.jparser.builder.NativeVariant
import java.time.Duration
import java.util.UUID

plugins { java }

val gameCore = project(path.substringBeforeLast(":platform:") + ":core")
val buildProgram = file("src/main/java/demo/android/BuildSharedLibApp.java")
val nativeCompiler = configurations.create("nativeCompiler") { isCanBeConsumed = false }

configurations.compileOnly { extendsFrom(nativeCompiler) }
tasks.compileJava { exclude { it.file == buildProgram } }

dependencies {
    implementation(project(gameCore.path))
    implementation(project(":examples:SharedLib:libB:bindings:cpp"))
    implementation(project(":examples:SharedLib:libC:bindings:cpp"))
    implementation(project(":examples:SharedLib:libD:bindings:cpp"))
    nativeCompiler(libs.jnative.core)
}

val abi = providers.gradleProperty("androidAbi").orElse("x86_64")
val appName = "sharedlib"
val platform = "android-${abi.get()}"
val bindings = configurations.runtimeClasspath.get()
val staticSdks = bindings.incoming.artifactView {
    withVariantReselection()
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
        attribute(Attribute.of("com.github.xpenatan.jparser.target", String::class.java), "$platform-static")
    }
}.files.filter { it.name.endsWith("-$platform-static.jar") }

val imports = layout.buildDirectory.dir("generated/jparser/jnative")
val generateJNativeBindings = tasks.register("generateJNativeBindings") {
    inputs.files(bindings, staticSdks)
    outputs.dir(imports)
    doLast { Builder.game(bindings.files).generateBindings(staticSdks.files, imports.get().asFile) }
}
sourceSets.main { java.srcDir(generateJNativeBindings.map { imports.get().dir("java") }) }

val prepared = layout.buildDirectory.dir("jparser/static")
val prepare = tasks.register("prepareJNativeStaticSdk") {
    inputs.files(bindings, staticSdks, generateJNativeBindings)
    inputs.property("platform", platform)
    outputs.dir(prepared)
    doLast {
        Builder.game(bindings.files).prepareSdk(platform, NativeVariant.STATIC, staticSdks.files,
            imports.get().asFile, prepared.get().asFile, emptyMap(), emptyMap())
    }
}

val work = layout.buildDirectory.dir(abi)
val buildJNativeStatic = tasks.register<JavaExec>("buildJNativeStatic") {
    group = "application"
    val app = sourceSets.main.get().runtimeClasspath
    val generated = generateJNativeBindings.map { imports.get().asFile }
    val sdk = prepare.map { prepared.get().asFile }
    classpath = nativeCompiler
    mainClass.set(buildProgram.absolutePath)
    inputs.file(buildProgram)
    inputs.files(app)
    inputs.dir(generated)
    inputs.dir(sdk)
    outputs.dir(work.map { it.dir("dist") })
    outputs.file(work.map { it.file("artifact.txt") })
    args(appName)
    argumentProviders.add(CommandLineArgumentProvider {
        listOf(work.get().asFile.path, generated.get().path, sdk.get().path, app.asPath)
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
