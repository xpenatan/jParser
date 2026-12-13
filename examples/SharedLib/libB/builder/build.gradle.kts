plugins {
    id("com.github.xpenatan.jParser")
}

jParser {
    mavenGroup.set("example.shared")
    libName.set("writer")
    cppSourcePath(file("src/main/cpp/source"))
    packageName.set("demo.shared.writer")
    apiArtifact.set("writer-core")
    nativeHeader.set("writer/Writer.hpp")
    facadeName.set("WriterApi")
    nativeDependency("corelib", "example.shared:corelib-core:0.1.0", "1")
    importType("corelib", "State", "demo.shared.corelib.State")
    webHost.set("corelib")
}
