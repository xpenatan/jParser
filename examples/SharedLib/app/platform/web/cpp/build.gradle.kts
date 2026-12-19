import com.github.xpenatan.jparser.builder.Builder
import com.github.xpenatan.jparser.builder.NativeVariant
import com.github.xpenatan.jparser.builder.cmake.EmscriptenToolchain

plugins { java }

val gameCore = project(path.substringBeforeLast(":platform:") + ":core")
val buildProgram = file("src/main/java/demo/web/BuildSharedLibApp.java")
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

val platform = "web"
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

val prepared = layout.buildDirectory.dir("jparser/web_static")
val prepare = tasks.register("prepareJNativeWebStaticSdk") {
    inputs.files(bindings, staticSdks, generateJNativeBindings)
    inputs.property("platform", platform)
    outputs.dir(prepared)
    doLast {
        Builder.game(bindings.files).prepareSdk(platform, NativeVariant.WEB_STATIC, staticSdks.files,
            imports.get().asFile, prepared.get().asFile, emptyMap(), emptyMap())
    }
}

val work = layout.buildDirectory.dir("web")
val buildJNativeStatic = tasks.register<JavaExec>("buildJNativeStatic") {
    group = "application"
    val app = sourceSets.main.get().runtimeClasspath
    val generated = generateJNativeBindings.map { imports.get().asFile }
    val sdk = prepare.map { prepared.get().asFile }
    classpath = nativeCompiler
    mainClass.set(buildProgram.absolutePath)
    inputs.file(buildProgram)
    doFirst { environment(EmscriptenToolchain.environmentForBuild()) }
    inputs.files(app)
    inputs.dir(generated)
    inputs.dir(sdk)
    outputs.dir(work.map { it.dir("dist") })
    outputs.file(work.map { it.file("artifact.txt") })
    args("index")
    argumentProviders.add(CommandLineArgumentProvider {
        listOf(work.get().asFile.path, generated.get().path, sdk.get().path, app.asPath)
    })
}

tasks.register<Sync>("assembleWeb") {
    group = "application"
    dependsOn(buildJNativeStatic)
    from(work.map { it.dir("dist") }) { include("index.js", "index.wasm") }
    from("src/main/resources")
    into(layout.buildDirectory.dir("dist/run"))
}
