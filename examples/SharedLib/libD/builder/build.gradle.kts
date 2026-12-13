plugins {
    id("com.github.xpenatan.jParser")
}

jParser {
    obfuscateBindings(true)
    mavenGroup.set("example.shared")
    libName.set("label")
    cppSourcePath(file("src/main/cpp/source"))
    packageName.set("demo.shared.label")
    apiArtifact.set("label-core")
    nativeHeader.set("label/Label.hpp")
    facadeName.set("LabelApi")
}
