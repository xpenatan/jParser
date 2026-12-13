plugins { id("com.github.xpenatan.jParser.consumer") }

jparserGame {
    nativeTarget.set("wasm")
    webApplication(file("../../../core/src/main/resources"))
}

dependencies {
    runtimeOnly("example.manual:manual-web:0.1.0")
}
