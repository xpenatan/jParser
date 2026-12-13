import com.github.xpenatan.jparser.gradle.JParserExtension
import com.github.xpenatan.jparser.gradle.bindingTarget

plugins {
    `java-library`
    id("com.github.xpenatan.jParser") apply false
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

val builder = parent!!.parent!!.project("builder")
// Defaults to this binding module's build/emscripten directory.
val emscripten = providers.provider { builder.extensions.getByType<JParserExtension>().emscriptenDirectory.get() }

val jsJar = tasks.register<Jar>("jsJar") {
    dependsOn("${builder.path}:buildNativeWebJs")
    archiveBaseName.set("corelib-web")
    archiveClassifier.set("js")
    from(emscripten.map { it.file("web_js/lib/corelib.js") })
}

val wasmJar = tasks.register<Jar>("wasmJar") {
    dependsOn("${builder.path}:buildNativeWeb")
    archiveBaseName.set("corelib-web")
    archiveClassifier.set("wasm")
    from(emscripten.map { it.file("web_wasm/lib/corelib.js") })
    from(emscripten.map { it.file("web_wasm/lib/corelib.wasm") })
}

configurations.consumable("jsNatives") {
    attributes.attribute(bindingTarget, "js")
    outgoing.artifact(jsJar)
}

configurations.consumable("wasmNatives") {
    attributes.attribute(bindingTarget, "wasm")
    outgoing.artifact(wasmJar)
}

tasks.assemble { dependsOn(jsJar, wasmJar) }
