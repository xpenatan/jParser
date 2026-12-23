plugins { `java-library` }

tasks.compileJava { options.release.set(17) }

val wasm = layout.buildDirectory.dir("emscripten/web_wasm/lib")

tasks.register<Jar>("web_wasm_jar") {
    archiveBaseName.set("reader-web")
    archiveClassifier.set("wasm-shared")
    from(wasm) { include("reader.wasm") }
}
