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
        mavenGroup.set("example.shared")
        libName.set("corelib")
        cppSourcePath("src/main/cpp/source")
        packageName.set("demo.shared.corelib")
        apiArtifact.set("corelib-core")
        nativeHeader.set("corelib/State.hpp")
        facadeName.set("CoreApi")
        webMain.set(true)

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
        }
    }

    web("release") {
        primaryArtifact()
        generateTask(true)
        cmake("-DCMAKE_BUILD_TYPE=Release")
        cppFlags("-fexceptions")
        linkerFlags("-fexceptions", "--no-entry")
        linkerFlags("-sEXPORTED_FUNCTIONS=@JP_WEB_EXPORTS@")
        linkerFlags("-sMODULARIZE=1", "-sEXPORT_NAME=jp_corelib")
        linkerFlags("-sALLOW_MEMORY_GROWTH=1", "-sALLOW_TABLE_GROWTH=1")
        linkerFlags("-sEXPORTED_RUNTIME_METHODS=HEAP8,UTF8ToString,addFunction,removeFunction,loadDynamicLibrary")
        linkerFlags("-sMAIN_MODULE=1")
    }
}
