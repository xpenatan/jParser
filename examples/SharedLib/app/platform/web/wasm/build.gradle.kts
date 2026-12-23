import com.github.xpenatan.jparser.builder.Builder
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier

plugins {
    java
    alias(libs.plugins.teavm)
}

val gameCore = project(path.substringBeforeLast(":platform:") + ":core")

dependencies {
    implementation(project(gameCore.path))
    implementation(project(":examples:SharedLib:libB:bindings:web"))
    implementation(project(":examples:SharedLib:libC:bindings:web"))
    implementation(project(":examples:SharedLib:libD:bindings:web"))
}

teavm {
    wasmGC {
        mainClass.set("demo.game.wasm.WasmMain")
        targetFileName.set("application.wasm")
        copyRuntime.set(true)
    }
}

val bindings = configurations.runtimeClasspath.get()
fun runtimes(classifier: String, label: Boolean) = bindings.incoming.artifactView {
    withVariantReselection()
    componentFilter {
        val isLabel = when (it) {
            is ProjectComponentIdentifier -> it.projectPath == ":examples:SharedLib:libD:bindings:web"
            is ModuleComponentIdentifier -> it.module == "label-web"
            else -> false
        }
        isLabel == label
    }
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
        attribute(Attribute.of("com.github.xpenatan.jparser.target", String::class.java), classifier)
    }
}.files

val shared = runtimes("wasm-shared", false)
val isolatedLabel = runtimes("wasm-standalone", true)
val sharedLabel = runtimes("wasm-shared", true)

val startup = gameCore.file("src/main/resources/main.js")

fun prepare(name: String, label: FileCollection, folder: String) = tasks.register(name) {
    val selected = shared + label
    val assets = layout.buildDirectory.dir(folder)
    inputs.files(bindings, selected, startup)
    outputs.dir(assets)
    doLast { Builder.game(bindings.files).prepareWeb(selected.files, assets.get().asFile, startup) }
}

val prepareWebAssets = prepare("prepareWebAssets", isolatedLabel, "web-assets")
val prepareSharedWebAssets = prepare("prepareSharedWebAssets", sharedLabel, "web-assets-shared")

fun assembleGame(name: String, assets: TaskProvider<Task>, folder: String) = tasks.register<Sync>(name) {
    into(layout.buildDirectory.dir(folder))
    duplicatesStrategy = DuplicatesStrategy.FAIL
    from(gameCore.file("src/main/resources")) { exclude("main.js") }
    from(assets)
    filesMatching("index.html") { expand("app" to "wasm") }
    from(tasks.named("generateWasmGC"))
    dependsOn("copyWasmGCRuntime")
}

val distribution = layout.buildDirectory.dir("dist/run")
val assembleWeb = assembleGame("assembleWeb", prepareWebAssets, "dist/run")
val assembleSharedWeb = assembleGame("assembleSharedWeb", prepareSharedWebAssets, "dist/shared")

tasks.assemble { dependsOn(assembleWeb) }
tasks.register<Exec>("run") {
    group = "application"
    dependsOn(assembleWeb)
    val server = if (File.separatorChar == '\\') "jwebserver.exe" else "jwebserver"
    val port = providers.gradleProperty("webPort").getOrElse("8000")
    commandLine(File(System.getProperty("java.home"), "bin/$server"), "-b", "127.0.0.1", "-p", port, "-d", distribution.get().asFile)
}
