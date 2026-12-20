import com.github.xpenatan.jparser.builder.CriticalMode
import com.github.xpenatan.jparser.builder.tool.LibraryBackend

plugins {
    id("com.github.xpenatan.jParser")
}

val androidToolchain = System.getenv("ANDROID_NDK_HOME")?.replace('\\', '/')?.let {
    arrayOf("-DCMAKE_TOOLCHAIN_FILE=$it/build/cmake/android.toolchain.cmake")
} ?: emptyArray()
val emscripten = System.getenv("EMSDK")?.replace('\\', '/')?.let {
    arrayOf(
        "-DCMAKE_TOOLCHAIN_FILE=$it/upstream/emscripten/cmake/Modules/Platform/Emscripten.cmake",
        "-DJP_WEBIDL_BINDER=$it/upstream/emscripten/tools/webidl_binder.py",
        "-DJP_WEBIDL_PYTHON=python"
    )
} ?: emptyArray()
val webGenerator = if (System.getProperty("os.name").startsWith("Windows")) "MinGW Makefiles" else "Unix Makefiles"

jParser {
    shared {
        cmake("-DCMAKE_POSITION_INDEPENDENT_CODE=ON", "-DCMAKE_CXX_STANDARD_REQUIRED=ON")
        mavenGroup.set("example.testlib")
        libName.set("testlib")
        packageName.set("demo.testlib")
        facadeName.set("TestLib")
        idlFile.set(file("src/main/cpp/TestLib.idl"))
        nativeHeader.set("testlib/TestLib.hpp")
        nativeHelpers("NativeInt", "NativeFloat3", "NativeFloatArray", "NativeString")
        manualOwnership("TextProbe")
        javaChar("TextProbe.codeUnit(S)S", "value")
        javaCharReturn("TextProbe.codeUnit(S)S")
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

        cmake("-DCMAKE_CXX_STANDARD=20")
        cppSourcePath("src/main/cpp/source/TestLib")
        addCppSource("src/main/cpp/source/extensions")
        cppInclude("src/**", "validation/**/*.cpp", "validation/**/*.cc")
        cppExclude("**/benchmarks/**")
        cppFlags("-DTESTLIB_ENABLE_VALIDATION=1")

        linux { cmake("-DCMAKE_INSTALL_RPATH=\$ORIGIN") }
        macos { cmake("-DCMAKE_INSTALL_RPATH=@loader_path") }
        android {
            architectures("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
            cmake(*androidToolchain)
            cmake("-DANDROID_ABI=@ARCH@", "-DCMAKE_ANDROID_ARCH_ABI=@ARCH@")
            cmake("-G", "Ninja")
            cmake("-DANDROID_PLATFORM=android-26", "-DANDROID_STL=c++_static")
        }
        web {
            cmake(*emscripten)
            cmake("-G", webGenerator)
        }
    }

    jni("debug") {
        generateTask(true)
        cmake("-DCMAKE_BUILD_TYPE=Debug", "-DBUILD_SHARED_LIBS=ON")
        windows {}
        linux {}
        macos {}
        android {}
    }

    jni("release") {
        primaryArtifact()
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
        windows {
            cmake("-DCMAKE_MSVC_RUNTIME_LIBRARY=MultiThreadedDLL")
        }
        linux {}
        macos {}
    }

    cpp("release_static") {
        primaryArtifact()
        generateTask(true)
        cmake("-DCMAKE_BUILD_TYPE=Release", "-DBUILD_SHARED_LIBS=OFF")
        windows {
            includeBridge(LibraryBackend.JNI, LibraryBackend.FFM)
            cmake("-DCMAKE_MSVC_RUNTIME_LIBRARY=MultiThreadedDLL")
        }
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
