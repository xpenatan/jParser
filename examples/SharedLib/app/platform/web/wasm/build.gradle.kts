plugins {
    id("com.github.xpenatan.jParser.consumer")
    alias(libs.plugins.teavm)
}

val gameCore = project(path.substringBeforeLast(":platform:") + ":core")

jParser {
    webApplication(file("../../../core/src/main/resources"))
}

dependencies {
    implementation(project(gameCore.path))
    implementation("example.shared:writer-web:0.1.0")
    implementation("example.shared:reader-web:0.1.0")
    implementation("example.shared:label-web:0.1.0")
}

teavm {
    wasmGC {
        mainClass.set("demo.game.WebMain")
        targetFileName.set("application.wasm")
        copyRuntime.set(true)
    }
}

tasks.withType<Sync>().matching { it.name == "assembleWeb" }.configureEach {
    filesMatching("index.html") { expand("app" to "wasm") }
    from(tasks.named("generateWasmGC"))
    dependsOn("copyWasmGCRuntime")
}
