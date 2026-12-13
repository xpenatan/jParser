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
        Builder testlib = configure(output);
        File installed = testlib.buildNative(NativeVariant.STATIC);
        LibraryArtifacts artifacts = testlib.artifacts();
        File classes = artifacts.compileApi(new File(output, "classes/api"));
        artifacts.api(List.of(classes)).write(new File(output, "core.jar"));
        artifacts.recipe().write(new File(output, "testlib-recipe.jar"));
        artifacts.headers().write(new File(output, "testlib-headers.jar"));
        String classifier = LibraryBackend.CPP.nativeClassifier(NativeVariant.STATIC, Builder.hostPlatform());
        artifacts.nativePackage(LibraryBackend.CPP, NativeVariant.STATIC, installed)
                .write(new File(output, "testlib-cpp-0.1.0-" + classifier + ".jar"));
    }

    public static Builder configure(File output) {
        return Builder.library(new File("."), "testlib", "demo.testlib", "testlib/TestLib.hpp")
                .facadeName("TestLib")
                .idlFile(new File("src/main/cpp/TestLib.idl"))
                .javaType("NativeObjects", "SampleValue[]")
                .publication("example.testlib", "core", "0.1.0")
                .cppSource(new File("src/main/cpp/source/TestLib"))
                .nativeBuild(builds -> {
                    builds.common(options -> {
                        options.addCppSource(new File("src/main/cpp/source/extensions"));
                        options.cppInclude("src/**", "validation/**/*.cpp", "validation/**/*.cc");
                        options.cppExclude("**/benchmarks/**");
                        options.define("TESTLIB_ENABLE_VALIDATION", "1");
                    });
                    builds.platform("web", options -> options.cppFlags("-Wall"));
                    builds.variant(NativeVariant.WEB, options -> options.linkerFlags("-sASSERTIONS=1"));
                })
                .buildDirectory(output);
    }

    private BuildLib() {
    }
}
