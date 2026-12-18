package com.github.xpenatan.jparser.builder;

import com.github.xpenatan.jparser.builder.game.GameBuilder;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static com.github.xpenatan.jparser.builder.NativeVariant.*;
import static com.github.xpenatan.jparser.builder.tool.LibraryBackend.JNI;
import static com.github.xpenatan.jparser.builder.tool.LibraryBackend.FFM;
import static com.github.xpenatan.jparser.builder.tool.LibraryBackend.CPP;
import static com.github.xpenatan.jparser.builder.tool.LibraryBackend.TEAVM;
import static org.junit.jupiter.api.Assertions.*;

class LibraryPlanTest {
    @TempDir Path root;

    private Builder library() throws Exception {
        var directory = Files.createDirectories(root.resolve("builder"));
        var source = Files.createDirectories(directory.resolve("src/main/cpp"));
        Files.writeString(source.resolve("counter.idl"), """
                interface Counter {
                    void Counter(long value);
                    long read();
                };
                """);
        return Builder.library(directory.toFile(), "counter", "example", "Counter.hpp");
    }

    @Test
    void isolatesAppleProjectsAndPinsTheRequestedArchitectureBeforeProjectInitialization() throws Exception {
        var sdk = library().cpp(c -> c.ios());
        var plan = sdk.plan();
        File generated = plan.generateBindings();
        for (var request : plan.requests()) {
            var project = request.project();
            request.build().generateCMake(sdk.getDirectory(), generated, List.of(), project);
            String cmake = Files.readString(project.toPath().resolve("CMakeLists.txt"));
            String arch = request.platform().endsWith("x86_64") ? "x86_64" : "arm64";
            String sysroot = request.platform().startsWith("ios-simulator-") ? "iphonesimulator" : "iphoneos";
            String preamble = cmake.substring(0, cmake.indexOf("project("));
            assertTrue(preamble.contains("set(CMAKE_OSX_ARCHITECTURES [=[" + arch + "]=] CACHE STRING"));
            assertTrue(preamble.contains("set(CMAKE_OSX_SYSROOT [=[" + sysroot + "]=] CACHE STRING"));
            String presets = Files.readString(project.toPath().resolve("CMakePresets.json"));
            assertTrue(presets.contains(request.platform() + "-static_objects"), presets);
        }
    }

    @Test
    void resolvesAllTargetsAndReplacementLinkageWithoutCompilers() throws Exception {
        var sdk = library();
        sdk.cpp(cpp -> {
            cpp.windows();
            cpp.linux();
            cpp.macos();
            cpp.android(t -> t.staticLibrary());
            cpp.ios(t -> t.staticLibrary());
            cpp.web(t -> t.staticLibrary());
            cpp.shared(t -> { t.sharedLibrary(); t.staticLibrary(); t.staticLibrary(); });
        });
        sdk.jni(j -> { j.windows(); j.linux(); j.macos(); j.android(); });
        sdk.ffm(f -> { f.windows(); f.linux(); f.macos(); });
        sdk.teavm(t -> { t.js(); t.wasm(); });
        var plan = sdk.plan();
        assertEquals(18, plan.targets().size());
        assertEquals(15, plan.targets().stream().map(t -> t.backend() + "." + t.platform()).distinct().count());
        assertEquals(plan.describe(), sdk.plan().describe());
        assertTrue(plan.describe().contains("target teavm.js WEB_JS"));
        assertTrue(plan.describe().stream().anyMatch(line -> line.startsWith("archive counter-cpp:web-static ")));
        assertFalse(Files.exists(root.resolve("builder/build")));
        assertEquals(Set.of(JNI, FFM, CPP, TEAVM), plan.bindings().backends());
        assertEquals(Set.of("js", "wasm"), plan.bindings().webFormats());
        assertEquals(4, plan.requests().stream().filter(r -> r.mobile() && r.backends().contains(JNI)).count());
        assertEquals(3, plan.requests().stream().filter(r -> r.platform().startsWith("ios-")).count());
        assertEquals(Set.of(JNI, FFM, CPP), plan.requests().stream().filter(r -> r.label().equals("Shared")).findFirst().orElseThrow().backends());
        assertEquals("web-static", plan.request(plan.require(CPP, "web", WEB_STATIC), null).classifier(CPP));
        assertEquals("android-arm64-v8a", plan.request(plan.require(JNI, "android", SHARED), "arm64-v8a").platform());
        assertThrows(IllegalArgumentException.class, () -> plan.require(JNI, "ios", SHARED));
        assertThrows(IllegalArgumentException.class, () -> plan.require(CPP, "android", SHARED));
        assertThrows(UnsupportedOperationException.class, () -> plan.targets().clear());
    }

    @Test
    void resolvesConsumerTargetsBeforeResolvingArchives() {
        assertEquals(List.of(STATIC, SHARED, STATIC_DEBUG, SHARED_DEBUG),
                GameBuilder.cppVariants(Builder.hostPlatform(), Map.of("external", "shared")));
        assertEquals(List.of(STATIC), GameBuilder.cppVariants("android-x86_64", Map.of()));
        assertEquals(List.of(STATIC), GameBuilder.cppVariants("ios-simulator-arm64", Map.of()));
        assertEquals(List.of(WEB_STATIC), GameBuilder.cppVariants("web", Map.of("math", "static")));
        for (String platform : List.of("ios-arm64", "ios-simulator-x86_64", "web")) {
            var error = assertThrows(IllegalArgumentException.class, () ->
                    GameBuilder.cppVariants(platform, Map.of("math", "shared")));
            assertTrue(error.getMessage().contains(platform));
        }
        assertThrows(IllegalArgumentException.class, () -> GameBuilder.cppVariants("web", Map.of("math", "unknown")));
        for (String invalid : List.of("android-x64", "ios-x86_64", "js", "wasm"))
            assertThrows(IllegalArgumentException.class, () -> GameBuilder.cppVariants(invalid, Map.of()));
        assertEquals(WEB_JS, NativeVariant.webRuntime("js"));
        assertEquals(WEB, NativeVariant.webRuntime("wasm"));
        assertThrows(IllegalArgumentException.class, () -> NativeVariant.webRuntime("web"));
    }

    @Test
    void defaultsAndErrorsAreScoped() throws Exception {
        var sdk = library().shared(b -> b.define("VERSION", "1"));
        assertTrue(sdk.plan().requests().isEmpty());
        sdk.cpp(c -> { c.windows(); c.macos(); c.linux(); });
        assertTrue(sdk.plan().targets().stream().allMatch(t -> t.variant() == STATIC));
        sdk.cpp(c -> c.web(t -> t.sharedLibrary()));
        assertTrue(assertThrows(IllegalArgumentException.class, sdk::plan).getMessage().contains("cpp.web"));
    }

    @Test
    void rejectsAmbiguousLegacyVariantOptionsInEitherOrder() throws Exception {
        var first = library().cppFlags(WEB, "-Wall").teavm(t -> t.js());
        var last = library().jni(j -> j.windows()).nativeBuild(n -> n.platform("windows", p -> p.cppFlags("/W4")));
        assertTrue(assertThrows(IllegalArgumentException.class, first::plan).getMessage().contains("web"));
        assertTrue(assertThrows(IllegalArgumentException.class, last::plan).getMessage().contains("windows"));
        assertDoesNotThrow(() -> library().cppFlags(WEB, "-Wall").plan());
    }

    @Test
    void isolatesDifferentFlagsAndMergesScopesInOrder() throws Exception {
        var sdk = library();
        sdk.ffm(f -> { f.windows(); f.linux(); f.macos(); });
        sdk.jni(j -> {
            j.windows(t -> t.define("PLATFORM", "3"));
            j.linux(t -> t.define("PLATFORM", "3"));
            j.macos(t -> t.define("PLATFORM", "3"));
            j.shared(t -> { t.define("PLATFORM", "2"); t.cppFlags("-DINNER"); });
        });
        sdk.shared(b -> b.cppFlags("-DOUTER").define("PLATFORM", "1"));
        var plan = sdk.plan();
        var jni = plan.requests().stream().filter(r -> r.backends().contains(JNI) && r.variant() == SHARED).findFirst().orElseThrow();
        var ffm = plan.requests().stream().filter(r -> r.backends().contains(FFM) && r.variant() == SHARED).findFirst().orElseThrow();
        assertNotEquals(jni.install(), ffm.install());
        assertThrows(IllegalArgumentException.class, () -> sdk.nativeBuild(SHARED));
        assertFalse(ffm.build().getBackends().contains(JNI));
        File output = plan.generateBindings();
        jni.build().generateCMake(sdk.getDirectory(), output, java.util.List.of(), jni.project());
        String cmake = Files.readString(jni.project().toPath().resolve("CMakeLists.txt"));
        assertTrue(cmake.contains("PLATFORM=3") && !cmake.contains("PLATFORM=1") && !cmake.contains("PLATFORM=2"));
        assertTrue(cmake.indexOf("-DOUTER") >= 0 && cmake.indexOf("-DINNER") > cmake.indexOf("-DOUTER"));
    }

    @Test
    void removesOnlyOwnedAdapterFilesAndGeneratesOnlyRequestedLoaders() throws Exception {
        var sdk = library().jni(j -> j.windows());
        var output = sdk.generate().toPath();
        assertTrue(Files.isDirectory(output.resolve("jni")));
        for (String folder : new String[]{"cpp", "ffm", "web"}) assertFalse(Files.exists(output.resolve(folder)));
        Path handwritten = sdk.adapterSource(JNI).toPath().resolve("User.java");
        Files.writeString(handwritten, "// user");
        var js = library().teavm(t -> t.js());
        js.generate();
        assertTrue(Files.isDirectory(output.resolve("web/loaders/js")));
        assertFalse(Files.exists(output.resolve("web/loaders/wasm")));
        assertTrue(ModuleJavaSources.ownedFiles("counter", sdk.adapterSource(JNI)).isEmpty());
        assertTrue(Files.exists(handwritten));
        assertFalse(Files.exists(output.resolve("jni")));
        library().teavm(t -> t.wasm()).generate();
        assertFalse(Files.exists(output.resolve("web/loaders/js")));
        assertTrue(Files.isDirectory(output.resolve("web/loaders/wasm")));
    }

    @Test
    void reportsThreeWayComparisonAtTheDeclarationUnlessCpp20IsSelected() throws Exception {
        var sdk = library().cpp(c -> { c.windows(); c.linux(); c.macos(); });
        Files.writeString(root.resolve("builder/src/main/cpp/counter.idl"), """
                interface Counter {
                    void Counter(long value);
                    [Operator="<=>"] long compare(long value);
                };
                """);
        var plan = sdk.plan();
        var output = plan.generateBindings();
        var request = plan.requests().get(0);
        var error = assertThrows(IllegalArgumentException.class,
                () -> request.build().generateCMake(sdk.getDirectory(), output, java.util.List.of(), request.project()));
        assertTrue(error.getMessage().contains("counter.idl:3: operator <=> requires C++20"), error.getMessage());
        sdk.shared(b -> b.cppStandard(20));
        var cpp20 = sdk.plan().requests().get(0);
        cpp20.build().generateCMake(sdk.getDirectory(), output, java.util.List.of(), cpp20.project());
        assertTrue(Files.readString(cpp20.project().toPath().resolve("CMakeLists.txt")).contains("CMAKE_CXX_STANDARD [=[20]=]"));
    }

    @Test
    void removesClassifiersOnlyWhenMarkedForThisLibraryAndVersion() throws Exception {
        var js = library().teavm(t -> t.js());
        var first = js.plan();
        first.generateBindings();
        var input = Files.createDirectories(root.resolve("install/lib"));
        Files.writeString(input.resolve("counter.js"), "test");
        var jars = Files.createDirectories(root.resolve("bindings/teavm/build/libs"));
        var jar = jars.resolve("counter-web-local-js.jar");
        var unmarked = jars.resolve("counter-web-local-private.jar");
        var other = jars.resolve("counter-web-previous-js.jar");
        first.nativeArchive(first.require(TEAVM, "js", WEB_JS), input.getParent().toFile()).write(jar.toFile());
        Files.copy(jar, other);
        Files.writeString(unmarked, "handwritten");
        first.generateBindings();
        assertTrue(Files.isRegularFile(jar));
        library().teavm(t -> t.wasm()).generate();
        assertFalse(Files.exists(jar));
        assertTrue(Files.isRegularFile(other));
        assertEquals("handwritten", Files.readString(unmarked));
    }
}
