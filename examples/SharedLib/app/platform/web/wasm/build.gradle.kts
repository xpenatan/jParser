import com.github.xpenatan.jparser.builder.Builder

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
        mainClass.set("demo.game.WebMain")
        targetFileName.set("application.wasm")
        copyRuntime.set(true)
    }
}

val bindings = configurations.runtimeClasspath.get()
val wasm = bindings.incoming.artifactView {
    withVariantReselection()
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
        attribute(Attribute.of("com.github.xpenatan.jparser.target", String::class.java), "wasm")
    }
}.files
val assets = layout.buildDirectory.dir("web-assets")
val prepareWebAssets = tasks.register("prepareWebAssets") {
    inputs.files(bindings, wasm)
    outputs.dir(assets)
    doLast { Builder.game(bindings.files).prepareWeb(wasm.files, assets.get().asFile) }
}

val distribution = layout.buildDirectory.dir("dist/run")
val assembleWeb = tasks.register<Sync>("assembleWeb") {
    into(distribution)
    duplicatesStrategy = DuplicatesStrategy.FAIL
    from(gameCore.file("src/main/resources"))
    from(prepareWebAssets)
    filesMatching("index.html") { expand("app" to "wasm") }
    from(tasks.named("generateWasmGC"))
    dependsOn("copyWasmGCRuntime")
}

tasks.assemble { dependsOn(assembleWeb) }
tasks.register<Exec>("run") {
    group = "application"
    dependsOn(assembleWeb)
    val server = if (File.separatorChar == '\\') "jwebserver.exe" else "jwebserver"
    val port = providers.gradleProperty("webPort").getOrElse("8000")
    commandLine(File(System.getProperty("java.home"), "bin/$server"), "-b", "127.0.0.1", "-p", port, "-d", distribution.get().asFile)
}
