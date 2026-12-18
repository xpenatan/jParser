plugins {
    id("com.github.xpenatan.jParser")
}

jParser {
    shared {
        mavenGroup.set("example.shared")
        libName.set("reader")
        cppSourcePath("src/main/cpp/source")
        packageName.set("demo.shared.reader")
        apiArtifact.set("reader-core")
        nativeHeader.set("reader/Reader.hpp")
        facadeName.set("ReaderApi")
        nativeDependency("corelib", "example.shared:corelib-core:0.1.0", "1")
        webHost.set("corelib")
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
        windows {}
        linux {}
        macos {}
        android { staticLibrary() }
        ios { staticLibrary() }
        web { staticLibrary() }
    }

    web {}
}
