plugins {
    id("com.github.xpenatan.jParser")
}

jParser {
    mavenGroup.set("example.shared")
    libName.set("reader")
    cppSourcePath(file("src/main/cpp/source"))
    packageName.set("demo.shared.reader")
    apiArtifact.set("reader-core")
    nativeHeader.set("reader/Reader.hpp")
    facadeName.set("ReaderApi")
    nativeDependency("corelib", "example.shared:corelib-core:0.1.0", "1")
    webHost.set("corelib")
}
