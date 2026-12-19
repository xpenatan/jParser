plugins {
    id("com.github.xpenatan.jParser")
}

jParser {
    shared {
        mavenGroup.set("example.shared")
        libName.set("corelib")
        cppSourcePath("src/main/cpp/source")
        packageName.set("demo.shared.corelib")
        apiArtifact.set("corelib-core")
        nativeHeader.set("corelib/State.hpp")
        facadeName.set("CoreApi")
        webMain.set(true)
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
