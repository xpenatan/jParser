plugins { `java-library` }

val wasm = layout.buildDirectory.dir("emscripten/web_wasm/lib")

tasks.register<Jar>("web_wasm_jar") {
    archiveBaseName.set("manual-web")
    archiveClassifier.set("wasm")
    from(wasm) { include("manual.js", "manual.wasm") }
}
