import com.github.xpenatan.jparser.builder.tool.LibraryBackend

plugins {
    id("com.github.xpenatan.jParser")
}

val webGenerator = if (System.getProperty("os.name").startsWith("Windows")) "MinGW Makefiles" else "Unix Makefiles"

jParser {
    shared {
        // Builder defaults to ABI 1, CMake 3.20 (C and CXX) and C++17.
        mavenGroup.set("example.shared")
        libName.set("writer")
        cppSourcePath("src/main/cpp/source") // Default source root is src/main/cpp.
        packageName.set("demo.shared.writer")
        apiArtifact.set("writer-core") // Defaults to "core".
        nativeHeader.set("writer/Writer.hpp")
        facadeName.set("WriterApi")
        nativeDependency("corelib", "example.shared:corelib-core:0.1.0", "1", "any")
        importType("corelib", "State", "demo.shared.corelib.State")
        webHost.set("corelib") // By default each web module runs independently.

        // Require C++17 and compile position-independent code for shared and combined libraries.
        cmake("-DCMAKE_POSITION_INDEPENDENT_CODE=ON", "-DCMAKE_CXX_STANDARD_REQUIRED=ON")

        // Find the shared corelib next to this library. CMake leaves install RPATH empty by default.
        linux { cmake("-DCMAKE_INSTALL_RPATH=\$ORIGIN") }
        macos { cmake("-DCMAKE_INSTALL_RPATH=@loader_path") }

        android {
            architectures("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
            androidNdkToolchain() // Uses ANDROID_NDK_HOME. The Builder has no default toolchain.
            cmake("-G", "Ninja")
            // The NDK derives CMAKE_ANDROID_ARCH_ABI from ANDROID_ABI and defaults to c++_static.
            cmake("-DANDROID_ABI=@ARCH@", "-DANDROID_PLATFORM=android-26")
        }

        web {
            emscriptenToolchain() // Uses EMSDK for both web targets.
            webIdlBinder("python") // Optional Emscripten compatibility check.
            cmake("-G", webGenerator)
        }
    }

    jni("debug") {
        generateTask(true) // Generation-only tasks are off by default.
        // The name only labels the task. CMake chooses the build type unless set here.
        cmake("-DCMAKE_BUILD_TYPE=Debug", "-DBUILD_SHARED_LIBS=ON")
        windows {} // Default x86_64
        linux {}   // Default x86_64
        macos {}   // Default x86_64 and aarch64
        android {} // Inherits the explicit ABIs from shared
    }

    jni("release") {
        primaryArtifact() // By default the classifier includes the build name. Omit it here.
        cmake("-DCMAKE_BUILD_TYPE=Release", "-DBUILD_SHARED_LIBS=ON")
        windows {}
        linux {}
        macos {}
        android {}
    }

    ffm("release") {
        primaryArtifact()
        cmake("-DCMAKE_BUILD_TYPE=Release", "-DBUILD_SHARED_LIBS=ON")
        windows {}
        linux {}
        macos {}
    }

    cpp("release_shared") {
        primaryArtifact()
        generateTask(true)
        cmake("-DCMAKE_BUILD_TYPE=Release", "-DBUILD_SHARED_LIBS=ON")
        windows {} // CMake defaults to MultiThreadedDLL for MSVC Release.
        linux {}
        macos {}
    }

    cpp("release_static") {
        primaryArtifact()
        generateTask(true)
        cmake("-DCMAKE_BUILD_TYPE=Release", "-DBUILD_SHARED_LIBS=OFF")
        windows { includeBridge(LibraryBackend.JNI, LibraryBackend.FFM) }
        linux { includeBridge(LibraryBackend.JNI, LibraryBackend.FFM) }
        macos { includeBridge(LibraryBackend.JNI, LibraryBackend.FFM) }
        android {}
        ios {
            cmake("-DCMAKE_SYSTEM_NAME=iOS")
            architecture("arm64", "-DCMAKE_OSX_ARCHITECTURES=arm64", "-DCMAKE_OSX_SYSROOT=iphoneos")
            architecture("simulator-arm64", "-DCMAKE_OSX_ARCHITECTURES=arm64", "-DCMAKE_OSX_SYSROOT=iphonesimulator")
            architecture("simulator-x86_64", "-DCMAKE_OSX_ARCHITECTURES=x86_64", "-DCMAKE_OSX_SYSROOT=iphonesimulator")
            cmake("-G", "Unix Makefiles")
            cmake("-DCMAKE_OSX_DEPLOYMENT_TARGET=15.0", "-DCMAKE_XCODE_ATTRIBUTE_CODE_SIGNING_ALLOWED=NO")
        }
        web {
            cFlags("-pthread")
            cppFlags("-pthread", "-fwasm-exceptions", "-sWASM_LEGACY_EXCEPTIONS=0")
            linkerFlags("-pthread", "-fwasm-exceptions", "-sWASM_LEGACY_EXCEPTIONS=0")
        }
    }

    web("release") {
        primaryArtifact()
        generateTask(true)
        cmake("-DCMAKE_BUILD_TYPE=Release")
        cppFlags("-fexceptions")
        linkerFlags("-fexceptions", "--no-entry")
        linkerFlags("-sEXPORTED_FUNCTIONS=@JP_WEB_EXPORTS@")
        linkerFlags("-sSIDE_MODULE=2")
    }
}
