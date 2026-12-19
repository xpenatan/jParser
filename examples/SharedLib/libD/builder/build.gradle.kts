plugins {
    id("com.github.xpenatan.jParser")
}

jParser {
    shared {
        obfuscateBindings(true)
        mavenGroup.set("example.shared")
        libName.set("label")
        cppSourcePath("src/main/cpp/source")
        packageName.set("demo.shared.label")
        apiArtifact.set("label-core")
        nativeHeader.set("label/Label.hpp")
        facadeName.set("LabelApi")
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
