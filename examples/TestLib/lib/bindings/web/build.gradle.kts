plugins { `java-library` }

val wasm = layout.buildDirectory.dir("emscripten/web_wasm/lib")

tasks.register<Jar>("web_wasm_jar") {
    archiveBaseName.set("testlib-web")
    archiveClassifier.set("wasm")
    from(wasm) { include("testlib.js", "testlib.wasm") }
}
