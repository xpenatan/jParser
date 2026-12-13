plugins {
    id("com.github.xpenatan.jParser")
}

jParser {
    mavenGroup.set("example.shared")
    libName.set("corelib")
    cppSourcePath(file("src/main/cpp/source"))
    packageName.set("demo.shared.corelib")
    apiArtifact.set("corelib-core")
    nativeHeader.set("corelib/State.hpp")
    facadeName.set("CoreApi")
    webMain.set(true)
}
