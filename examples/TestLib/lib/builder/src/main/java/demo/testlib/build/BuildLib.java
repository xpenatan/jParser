package demo.testlib.build;

import com.github.xpenatan.jparser.builder.Builder;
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
        var target = plan.require(LibraryBackend.CPP, Builder.hostPlatform().split("-")[0], NativeVariant.STATIC);
        File installed = plan.buildNative(target, plan.generateBindings(), List.of());
        LibraryArtifacts artifacts = plan.artifacts();
        File classes = artifacts.compileApi(new File(output, "classes/api"));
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

        library.shared(s -> {
            s.facadeName("TestLib");
            s.idlFile(new File("src/main/cpp/TestLib.idl"));
            s.prebuiltSdk(engine, "testlib_engine");
            s.cppStandard(20);
            s.cppSource(new File("src/main/cpp/source/TestLib"));
            s.addCppSource(new File("src/main/cpp/source/extensions"));
            s.cppInclude("src/**", "validation/**/*.cpp", "validation/**/*.cc");
            s.cppExclude("**/benchmarks/**");
            s.define("TESTLIB_ENABLE_VALIDATION", "1");
        });

        library.jni(jni -> {
            jni.windows();
            jni.linux();
            jni.macos();
            jni.android();
        });

        library.jni("debug", jni -> {
            jni.cmake("-DCMAKE_BUILD_TYPE=Debug");
            jni.shared(options -> options.debugSymbols(true));
            jni.windows();
            jni.linux();
            jni.macos();
            jni.android();
        });

        library.jni("release", jni -> {
            jni.cmake("-DCMAKE_BUILD_TYPE=Release");
            jni.windows();
            jni.linux();
            jni.macos();
            jni.android();
        });

        library.ffm(ffm -> {
            ffm.windows();
            ffm.linux();
            ffm.macos();
        });

        library.cpp(cpp -> {
            cpp.shared(s -> {
                s.staticLibrary();
                s.sharedLibrary();
            });
            cpp.windows(w -> w.cmake("-DCMAKE_BUILD_TYPE=Release"));
            cpp.linux();
            cpp.macos();
            cpp.android(t -> t.staticLibrary());
            cpp.ios(t -> t.staticLibrary());
            cpp.web(t -> {
                t.staticLibrary();
                t.cppFlags("-Wall");
            });
        });

        library.web(web -> {
            web.cppFlags("-Wall");
            web.linkerFlags("-sASSERTIONS=1");
        });
        return library.buildDirectory(output);
    }

    private BuildLib() {
    }
}
