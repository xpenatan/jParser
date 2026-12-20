package demo.testlib.build;

import com.github.xpenatan.jparser.builder.Builder;
import com.github.xpenatan.jparser.builder.CriticalMode;
import com.github.xpenatan.jparser.builder.LibraryArtifacts;
import com.github.xpenatan.jparser.builder.NativeVariant;
import com.github.xpenatan.jparser.builder.tool.LibraryBackend;
import java.io.File;
import java.util.List;

/** Run from TestLib's lib/builder directory with the jParser Builder SDK on the classpath. */
public final class BuildLib {
    public static void main(String[] args) {
        File output = new File("build/standalone");
        Builder testlib = configure(output, args.length == 0 ? null : new File(args[0]));
        var plan = testlib.plan();
        var target = plan.require(LibraryBackend.CPP, "release_static", Builder.hostPlatform().split("-")[0], NativeVariant.STATIC);
        File installed = plan.buildNative(target, plan.generateBindings(), List.of());
        LibraryArtifacts artifacts = plan.artifacts();
        File classes = artifacts.compileApi(new File(output, "classes/api"), List.of(), 17);
        artifacts.api(List.of(classes)).write(new File(output, "core.jar"));
        artifacts.recipe().write(new File(output, "testlib-recipe.jar"));
        artifacts.headers().write(new File(output, "testlib-headers.jar"));
        String classifier = LibraryBackend.CPP.nativeClassifier(NativeVariant.STATIC, Builder.hostPlatform());
        plan.nativeArchive(target, installed)
                .write(new File(output, "testlib-cpp-0.1.0-" + classifier + ".jar"));
    }

    public static Builder configure(File output) {
        return configure(output, null);
    }

    public static Builder configure(File output, File engine) {
        var library = Builder.library(new File("."), "testlib", "demo.testlib", "testlib/TestLib.hpp")
                .publication("example.testlib", "core", "0.1.0");

        String webGenerator = Builder.hostPlatform().startsWith("windows-") ? "MinGW Makefiles" : "Unix Makefiles";

        library.shared(s -> {
            // Builder defaults to ABI 1, CMake 3.20 (C and CXX) and C++17.
            s.nativeHelpers("NativeInt", "NativeFloat3", "NativeFloatArray", "NativeString");
            s.manualOwnership("TextProbe");
            s.javaChar("TextProbe.codeUnit(S)S", "value");
            s.javaCharReturn("TextProbe.codeUnit(S)S");
            // All FFM calls are ordinary by default. Both builds use the same selection.
            s.ffm(f -> {
                f.criticalMethodListener(method -> method.key().equals("ValueView.read()I")
                        ? CriticalMode.ENABLE : CriticalMode.INHERIT);
                f.downcallHelper(true);
                f.nativeUtils(true);
                f.symbolMap(true);
                f.directBuffer("Transfers.paintBytes(Ljava/nio/ByteBuffer;)V", "data");
                f.cStringInput("TextProbe.echoText(Ljava/lang/String;)Ljava/lang/String;", "text");
                f.cStringReturn("TextProbe.echoText(Ljava/lang/String;)Ljava/lang/String;", 4096);
            });
            s.facadeName("TestLib");
            s.idlFile(new File("src/main/cpp/TestLib.idl")); // Default filename is testlib.idl.
            s.prebuiltSdk(engine, "testlib_engine");
            // TestLib needs C++20 for <=>. Use position-independent code for shared and combined libraries.
            s.cmake("-DCMAKE_CXX_STANDARD=20", "-DCMAKE_CXX_STANDARD_REQUIRED=ON", "-DCMAKE_POSITION_INDEPENDENT_CODE=ON");
            s.cppSource(new File("src/main/cpp/source/TestLib")); // Default source root is src/main/cpp.
            s.addCppSource(new File("src/main/cpp/source/extensions"));
            s.cppInclude("src/**", "validation/**/*.cpp", "validation/**/*.cc");
            s.cppExclude("**/benchmarks/**");
            s.cppFlags("-DTESTLIB_ENABLE_VALIDATION=1");

            // Only needed to find the optional prebuilt testlib_engine_shared beside the binding.
            s.linux(t -> t.cmake("-DCMAKE_INSTALL_RPATH=$ORIGIN"));
            s.macos(t -> t.cmake("-DCMAKE_INSTALL_RPATH=@loader_path"));
            s.android(t -> {
                t.architectures("arm64-v8a", "armeabi-v7a", "x86", "x86_64");
                t.androidNdkToolchain(); // Uses ANDROID_NDK_HOME. The Builder has no default toolchain.
                t.cmake("-G", "Ninja");
                // The NDK derives CMAKE_ANDROID_ARCH_ABI from ANDROID_ABI and defaults to c++_static.
                t.cmake("-DANDROID_ABI=@ARCH@", "-DANDROID_PLATFORM=android-26");
            });
            s.web(t -> {
                t.emscriptenToolchain(); // Uses EMSDK for both web targets.
                t.webIdlBinder("python"); // Optional Emscripten compatibility check.
                t.cmake("-G", webGenerator);
            });
        });

        library.jni("debug", jni -> {
            jni.generateTask(true); // Generation-only tasks are off by default.
            // The name only labels the task. CMake chooses the build type unless set here.
            jni.cmake("-DCMAKE_BUILD_TYPE=Debug", "-DBUILD_SHARED_LIBS=ON");
            jni.windows(); // Default x86_64
            jni.linux();   // Default x86_64
            jni.macos();   // Default x86_64 and aarch64
            jni.android(); // Inherits the explicit ABIs from shared
        });

        library.jni("release", jni -> {
            jni.primaryArtifact(); // By default the classifier includes the build name. Omit it here.
            jni.cmake("-DCMAKE_BUILD_TYPE=Release", "-DBUILD_SHARED_LIBS=ON");
            jni.windows();
            jni.linux();
            jni.macos();
            jni.android();
        });

        library.ffm("debug", ffm -> {
            ffm.cmake("-DCMAKE_BUILD_TYPE=Debug", "-DBUILD_SHARED_LIBS=ON");
            ffm.windows();
            ffm.linux();
            ffm.macos();
        });

        library.ffm("release", ffm -> {
            ffm.primaryArtifact();
            ffm.cmake("-DCMAKE_BUILD_TYPE=Release", "-DBUILD_SHARED_LIBS=ON");
            ffm.windows();
            ffm.linux();
            ffm.macos();
        });

        library.cpp("release_shared", cpp -> {
            cpp.primaryArtifact();
            cpp.generateTask(true);
            cpp.cmake("-DCMAKE_BUILD_TYPE=Release", "-DBUILD_SHARED_LIBS=ON");
            cpp.windows(); // CMake defaults to MultiThreadedDLL for MSVC Release.
            cpp.linux();
            cpp.macos();
        });

        library.cpp("release_static", cpp -> {
            cpp.primaryArtifact();
            cpp.generateTask(true);
            cpp.cmake("-DCMAKE_BUILD_TYPE=Release", "-DBUILD_SHARED_LIBS=OFF");
            cpp.windows(t -> t.includeBridge(LibraryBackend.JNI, LibraryBackend.FFM));
            cpp.linux(t -> t.includeBridge(LibraryBackend.JNI, LibraryBackend.FFM));
            cpp.macos(t -> t.includeBridge(LibraryBackend.JNI, LibraryBackend.FFM));
            cpp.android();
            cpp.ios(t -> {
                t.cmake("-DCMAKE_SYSTEM_NAME=iOS");
                t.architecture("arm64", "-DCMAKE_OSX_ARCHITECTURES=arm64", "-DCMAKE_OSX_SYSROOT=iphoneos");
                t.architecture("simulator-arm64", "-DCMAKE_OSX_ARCHITECTURES=arm64", "-DCMAKE_OSX_SYSROOT=iphonesimulator");
                t.architecture("simulator-x86_64", "-DCMAKE_OSX_ARCHITECTURES=x86_64", "-DCMAKE_OSX_SYSROOT=iphonesimulator");
                t.cmake("-G", "Unix Makefiles");
                t.cmake("-DCMAKE_OSX_DEPLOYMENT_TARGET=15.0", "-DCMAKE_XCODE_ATTRIBUTE_CODE_SIGNING_ALLOWED=NO");
            });
            cpp.web(t -> {
                t.cFlags("-pthread");
                t.cppFlags("-pthread", "-fwasm-exceptions", "-sWASM_LEGACY_EXCEPTIONS=0");
                t.linkerFlags("-pthread", "-fwasm-exceptions", "-sWASM_LEGACY_EXCEPTIONS=0");
                t.cppFlags("-Wall");
            });
        });

        library.web("release", web -> {
            web.primaryArtifact();
            web.generateTask(true);
            web.cmake("-DCMAKE_BUILD_TYPE=Release");
            web.cppFlags("-fexceptions");
            web.linkerFlags("-fexceptions", "--no-entry");
            web.linkerFlags("-sEXPORTED_FUNCTIONS=@JP_WEB_EXPORTS@");
            web.linkerFlags("-sMODULARIZE=1", "-sEXPORT_NAME=jp_testlib");
            web.linkerFlags("-sALLOW_MEMORY_GROWTH=1", "-sALLOW_TABLE_GROWTH=1");
            web.linkerFlags("-sEXPORTED_RUNTIME_METHODS=HEAP8,UTF8ToString,addFunction,removeFunction");
            web.cppFlags("-Wall");
            web.linkerFlags("-sASSERTIONS=1");
        });

        return library.buildDirectory(output);
    }

    private BuildLib() {
    }
}
