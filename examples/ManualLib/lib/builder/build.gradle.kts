plugins {
    id("com.github.xpenatan.jParser")
}

jParser {
    shared {
        mavenGroup.set("example.manual")
        libName.set("manual")
        cppSourcePath("src/main/cpp/source/ManualLib")
        packageName.set("demo.manual")
        nativeHeader.set("math/math.h")
        facadeName.set("MathLibrary")
        bindSymbol("ManualMath.internal_native_echoBits(J)J", "jp_manual_v1_echo_bits")
        bindSymbol("ManualMath.packedVersion()I", "jp_manual_v1_packed_version")
    }

    jni {
        windows {}
        linux {}
        macos {}
        android {}
    }

    jni("debug") {
        cmake("-DCMAKE_BUILD_TYPE=Debug")
        windows {}
        linux {}
        macos {}
        android {}
    }

    jni("release") {
        cmake("-DCMAKE_BUILD_TYPE=Release")
        windows {}
        linux {}
        macos {}
        android {}
    }

    ffm {
        windows {}
        linux {}
        macos {}
    }

    cpp {
        shared {
            staticLibrary()
            sharedLibrary()
        }
        windows { cmake("-DCMAKE_BUILD_TYPE=Release") }
        linux {}
        macos {}
        android { staticLibrary() }
        ios { staticLibrary() }
        web { staticLibrary() }
    }

    web {}
}
