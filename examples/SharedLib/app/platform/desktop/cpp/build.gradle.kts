import com.github.xpenatan.jparser.builder.Builder
import com.github.xpenatan.jparser.builder.NativeVariant

plugins { java }

val gameCore = project(path.substringBeforeLast(":platform:") + ":core")
val buildProgram = file("src/main/java/demo/game/BuildSharedLibApp.java")
val nativeCompiler = configurations.create("nativeCompiler") { isCanBeConsumed = false }

configurations.compileOnly { extendsFrom(nativeCompiler) }
tasks.compileJava { exclude { it.file == buildProgram } }

val recipes = configurations.create("recipes") { isCanBeConsumed = false; isTransitive = false }
val sharedSdks = configurations.create("sharedSdks") { isCanBeConsumed = false; isTransitive = false }
val labelSdk = configurations.create("labelSdk") { isCanBeConsumed = false; isTransitive = false }

dependencies {
    implementation(project(gameCore.path))
    implementation(project(":examples:SharedLib:libB:bindings:cpp"))
    implementation(project(":examples:SharedLib:libC:bindings:cpp"))
    implementation(project(":examples:SharedLib:libD:bindings:cpp"))
    recipes(project(":examples:SharedLib:libA:builder", configuration = "jparserRecipeElements"))
    recipes(project(":examples:SharedLib:libB:builder", configuration = "jparserRecipeElements"))
    recipes(project(":examples:SharedLib:libC:builder", configuration = "jparserRecipeElements"))
    recipes(project(":examples:SharedLib:libD:builder", configuration = "jparserRecipeElements"))
    sharedSdks(project(":examples:SharedLib:libA:builder", configuration = "jparserNativeSharedElements"))
    sharedSdks(project(":examples:SharedLib:libB:builder", configuration = "jparserNativeSharedElements"))
    sharedSdks(project(":examples:SharedLib:libC:builder", configuration = "jparserNativeSharedElements"))
    sharedSdks(project(":examples:SharedLib:libD:builder", configuration = "jparserNativeSharedElements"))
    labelSdk(project(":examples:SharedLib:libD:builder", configuration = "jparserNativeSharedElements"))
    nativeCompiler(libs.jnative.core)
}

val platform = Builder.hostPlatform()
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
    inputs.files(bindings, recipes)
    outputs.dir(imports)
    doLast { Builder.game(bindings.files).generateBindings(recipes.files, imports.get().asFile) }
}
sourceSets.main { java.srcDir(generateJNativeBindings.map { imports.get().dir("java") }) }

fun nativeApplication(variant: NativeVariant) {
    val linkage = variant.taskSuffix
    val mixed = variant == NativeVariant.STATIC && !project.hasProperty("allStatic")
    val overrides = if (mixed) mapOf("label" to "shared") else emptyMap()
    val archives = when {
        variant == NativeVariant.SHARED -> sharedSdks
        mixed -> staticSdks.filter { !it.name.startsWith("label-cpp-") } + labelSdk
        else -> staticSdks
    }
    val prepared = layout.buildDirectory.dir("jparser/${variant.directoryName}")
    val prepare = tasks.register("prepareJNative${linkage}Sdk") {
        inputs.files(bindings, archives, generateJNativeBindings)
        outputs.dir(prepared)
        doLast {
            Builder.game(bindings.files).prepareSdk(variant, archives.files, imports.get().asFile, prepared.get().asFile, overrides)
        }
    }
    val mode = linkage.lowercase()
    val target = project.name
    val executable = if (File.separatorChar == '\\') "$target.exe" else target
    val work = layout.buildDirectory.dir(mode)
    val dist = layout.buildDirectory.dir("dist/jnative-$mode")
    val compile = tasks.register<JavaExec>("buildJNative$linkage") {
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
        outputs.file(work.map { it.file("native/release/$executable") })
        args(target)
        argumentProviders.add(CommandLineArgumentProvider {
            listOf(work.get().asFile.path, generated.get().path, sdk.get().path, app.asPath)
        })
    }
    val install = tasks.register<Sync>("installJNative$linkage") {
        group = "application"
        from(compile)
        from(prepare.map { prepared.get().dir("runtime") })
        into(dist)
    }
    tasks.register<Exec>("runJNative$linkage") {
        group = "application"
        dependsOn(install)
        workingDir(dist)
        commandLine(dist.get().file(executable).asFile)
    }
}

nativeApplication(NativeVariant.STATIC)
nativeApplication(NativeVariant.SHARED)
