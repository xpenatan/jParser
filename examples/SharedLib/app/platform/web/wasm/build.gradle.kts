plugins { id("com.github.xpenatan.jParser.consumer") }

jparserGame {
    nativeTarget.set("wasm")
    webApplication(file("../../../core/src/main/resources"))
}

dependencies {
    runtimeOnly("example.shared:writer-web:0.1.0")
    runtimeOnly("example.shared:reader-web:0.1.0")
    runtimeOnly("example.shared:label-web:0.1.0")
}
