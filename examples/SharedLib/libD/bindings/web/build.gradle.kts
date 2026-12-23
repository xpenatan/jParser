plugins { `java-library` }

tasks.compileJava { options.release.set(17) }

val wasm = layout.buildDirectory.dir("emscripten/web_wasm/lib")

tasks.register<Jar>("web_wasm_jar") {
    archiveBaseName.set("label-web")
    archiveClassifier.set("wasm-standalone")
    from(wasm) { include("label.js", "label.wasm") }
}
