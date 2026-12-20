import com.github.xpenatan.jparser.builder.CriticalMode
import com.github.xpenatan.jparser.builder.tool.LibraryBackend

plugins {
    id("com.github.xpenatan.jParser")
}

val webGenerator = if (System.getProperty("os.name").startsWith("Windows")) "MinGW Makefiles" else "Unix Makefiles"

jParser {
    shared {
        // Builder defaults to ABI 1, CMake 3.20 (C and CXX) and C++17.
        mavenGroup.set("example.testlib")
        libName.set("testlib")
        packageName.set("demo.testlib")
        facadeName.set("TestLib")
        idlFile.set(file("src/main/cpp/TestLib.idl")) // Default filename is testlib.idl.
        nativeHeader.set("testlib/TestLib.hpp")
        nativeHelpers("NativeInt", "NativeFloat3", "NativeFloatArray", "NativeString")
        manualOwnership("TextProbe")
        javaChar("TextProbe.codeUnit(S)S", "value")
        javaCharReturn("TextProbe.codeUnit(S)S")
        // All FFM calls are ordinary by default. Both builds use the same selection.
        ffm {
            criticalMethodListener { method ->
                if (method.key() == "ValueView.read()I") CriticalMode.ENABLE
                else CriticalMode.INHERIT
            }
            downcallHelper(true)
            nativeUtils(true)
            symbolMap(true)
            directBuffer("Transfers.paintBytes(Ljava/nio/ByteBuffer;)V", "data")
            cStringInput("TextProbe.echoText(Ljava/lang/String;)Ljava/lang/String;", "text")
            cStringReturn("TextProbe.echoText(Ljava/lang/String;)Ljava/lang/String;", 4096)
        }
        prebuiltSdk(providers.gradleProperty("testlibEngine"), "testlib_engine")

        // TestLib needs C++20 for <=>. Use position-independent code for shared and combined libraries.
        cmake("-DCMAKE_CXX_STANDARD=20", "-DCMAKE_CXX_STANDARD_REQUIRED=ON", "-DCMAKE_POSITION_INDEPENDENT_CODE=ON")
        cppSourcePath("src/main/cpp/source/TestLib") // Default source root is src/main/cpp.
        addCppSource("src/main/cpp/source/extensions")
        cppInclude("src/**", "validation/**/*.cpp", "validation/**/*.cc")
        cppExclude("**/benchmarks/**")
        cppFlags("-DTESTLIB_ENABLE_VALIDATION=1")

        // Only needed to find the optional prebuilt testlib_engine_shared beside the binding.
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

    ffm("debug") {
        cmake("-DCMAKE_BUILD_TYPE=Debug", "-DBUILD_SHARED_LIBS=ON")
        windows {}
        linux {}
        macos {}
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
            cppFlags("-Wall")
        }
    }

    web("release") {
        primaryArtifact()
        generateTask(true)
        cmake("-DCMAKE_BUILD_TYPE=Release")
        cppFlags("-fexceptions")
        linkerFlags("-fexceptions", "--no-entry")
        linkerFlags("-sEXPORTED_FUNCTIONS=@JP_WEB_EXPORTS@")
        linkerFlags("-sMODULARIZE=1", "-sEXPORT_NAME=jp_testlib")
        linkerFlags("-sALLOW_MEMORY_GROWTH=1", "-sALLOW_TABLE_GROWTH=1")
        linkerFlags("-sEXPORTED_RUNTIME_METHODS=HEAP8,UTF8ToString,addFunction,removeFunction")
        cppFlags("-Wall")
        linkerFlags("-sASSERTIONS=1")
    }
}

dependencies {
    implementation("com.github.xpenatan.jParser:gen-build-tool:${jParser.toolVersion}")
}
