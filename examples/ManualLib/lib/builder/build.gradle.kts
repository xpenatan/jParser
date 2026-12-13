plugins {
    id("com.github.xpenatan.jParser")
}

jParser {
    mavenGroup.set("example.manual")
    libName.set("manual")
    cppSourcePath(file("src/main/cpp/source/ManualLib"))
    packageName.set("demo.manual")
    nativeHeader.set("math/math.h")
    facadeName.set("MathLibrary")
    bindSymbol("ManualMath.internal_native_echoBits(J)J", "jp_manual_v1_echo_bits")
    bindSymbol("ManualMath.packedVersion()I", "jp_manual_v1_packed_version")
}
