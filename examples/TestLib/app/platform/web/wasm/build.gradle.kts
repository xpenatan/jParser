plugins { id("com.github.xpenatan.jParser.consumer") }

jparserGame {
    nativeTarget.set("wasm")
    webApplication(file("../../../core/src/main/resources"))
}

dependencies {
    runtimeOnly("example.testlib:testlib-web:0.1.0")
}
