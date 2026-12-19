package com.github.xpenatan.jparser.builder;

import com.github.xpenatan.jparser.builder.game.GameBuilder;
import com.github.xpenatan.jparser.builder.tool.LibraryBackend;
import java.io.File;
import java.io.UncheckedIOException;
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
        sdk.web();
        var plan = sdk.plan();
        assertEquals(17, plan.targets().size());
        assertEquals(14, plan.targets().stream().map(t -> t.backend() + "." + t.platform()).distinct().count());
        assertEquals(plan.describe(), sdk.plan().describe());
        assertTrue(plan.describe().contains("target web WEB"));
        assertTrue(plan.describe().stream().anyMatch(line -> line.startsWith("archive counter-cpp:web-static ")));
        assertFalse(Files.exists(root.resolve("builder/build")));
        assertEquals(Set.of(JNI, FFM, CPP, LibraryBackend.WEB), plan.bindings().backends());
        for (var request : plan.requests()) {
            boolean debug = request.variant() == SHARED_DEBUG || request.variant() == STATIC_DEBUG;
            assertEquals(debug ? "Debug" : "", request.build().getConfiguration(), request::label);
            assertEquals(DebugSymbols.TOOLCHAIN, request.build().getDebugSymbols(), request::label);
        }
        assertEquals("wasm", plan.request(plan.require(LibraryBackend.WEB, "web", WEB), null).classifier(LibraryBackend.WEB));
        var tasks = plan.requests().stream().map(LibraryPlan.Request::producerTask).toList();
        assertEquals(tasks.size(), Set.copyOf(tasks).size());
        assertTrue(tasks.stream().noneMatch(name -> name.startsWith("shared_")));
        assertTrue(tasks.containsAll(List.of("jni_compile_shared", "cpp_compile_static", "cpp_web_compile_static",
                "jni_android_arm64_v8a_compile_shared", "cpp_ios_simulator_x86_64_compile_static", "web_compile_wasm")));
        for (var backend : plan.bindings().backends()) {
            for (var payload : plan.payloads(backend)) assertTrue(tasks.contains(payload.producerTask()));
        }
        assertEquals(4, plan.requests().stream().filter(r -> r.mobile() && r.backends().contains(JNI)).count());
        assertEquals(3, plan.requests().stream().filter(r -> r.platform().startsWith("ios-")).count());
        var merged = plan.requests().stream().filter(r -> r.label().equals("Shared")).findFirst().orElseThrow();
        assertEquals(Set.of(JNI, FFM, CPP), merged.backends());
        for (var backend : merged.backends()) {
            assertTrue(plan.payloads(backend).stream().anyMatch(payload -> payload.producerTask().equals(merged.producerTask())));
        }
        assertEquals("web-static", plan.request(plan.require(CPP, "web", WEB_STATIC), null).classifier(CPP));
        assertEquals("android-arm64-v8a", plan.request(plan.require(JNI, "android", SHARED), "arm64-v8a").platform());
        assertThrows(IllegalArgumentException.class, () -> plan.require(JNI, "ios", SHARED));
        assertThrows(IllegalArgumentException.class, () -> plan.require(CPP, "android", SHARED));
        assertThrows(UnsupportedOperationException.class, () -> plan.targets().clear());
    }

    @Test
    void namedBlocksAreIndependentOfBuildTypeAndShareOnlyGeneratedJava() throws Exception {
        var sdk = library().cmake("-DCOLOR=blue");
        sdk.jni(j -> { j.windows(); j.linux(); j.macos(); });
        sdk.jni("debug", j -> { j.windows(); j.linux(); j.macos(); });
        sdk.jni("release", j -> {
            j.cmake("-DCMAKE_BUILD_TYPE=Debug", "-DCOLOR=green");
            j.shared(s -> s.define("TRACE", "1"));
            j.windows(); j.linux(); j.macos();
            j.android(a -> a.cmake("-DCOLOR=red", "-DCMAKE_BUILD_TYPE=RelWithDebInfo"));
        });
        var plan = sdk.plan();
        String host = Builder.hostPlatform();
        String os = host.split("-")[0];
        var plain = plan.request(plan.require(JNI, os, SHARED), null);
        var debug = plan.request(plan.require(JNI, "debug", os, SHARED), null);
        var release = plan.request(plan.require(JNI, "release", os, SHARED), null);
        var android = plan.request(plan.require(JNI, "release", "android", SHARED), "arm64-v8a");
        assertEquals(Set.of(JNI), plan.bindings().backends());
        assertEquals("", debug.build().getConfiguration());
        assertEquals("Debug", release.build().getConfiguration());
        assertEquals("RelWithDebInfo", android.build().getConfiguration());
        assertEquals(DebugSymbols.TOOLCHAIN, debug.build().getDebugSymbols());
        assertEquals(DebugSymbols.TOOLCHAIN, release.build().getDebugSymbols());
        assertEquals(DebugSymbols.TOOLCHAIN, android.build().getDebugSymbols());
        assertEquals("red", android.build().getCmakeDefinitions().get("COLOR"));
        assertEquals("green", release.build().getCmakeDefinitions().get("COLOR"));
        assertEquals("blue", debug.build().getCmakeDefinitions().get("COLOR"));
        assertEquals("jni_debug_compile_shared", debug.producerTask());
        assertEquals("jni_release_android_arm64_v8a_compile_shared", android.producerTask());
        assertEquals(host + "-release", release.classifier(JNI));
        assertEquals(host, plain.classifier(JNI));
        assertNotEquals(plain.install(), debug.install());
        assertNotEquals(debug.work(), release.work());
        assertNotEquals(debug.project(), release.project());
        assertEquals(7, plan.payloads(JNI).size());
        var generated = plan.generateBindings();
        for (var request : List.of(debug, release)) {
            request.build().generateCMake(sdk.getDirectory(), generated, List.of(), request.project());
            var project = request.project().toPath();
            var cmake = Files.readString(project.resolve("CMakeLists.txt"));
            assertEquals(request == release, cmake.contains("TRACE=1"));
            assertFalse(cmake.contains("set(JP_DEBUG_SYMBOLS "));
            assertFalse(cmake.contains("set(CMAKE_CXX_STANDARD "));
            assertFalse(cmake.contains("set(CMAKE_CXX_STANDARD_REQUIRED "));
            var preset = Files.readString(project.resolve("CMakePresets.json"));
            if (request == debug) {
                assertFalse(cmake.contains("set(CMAKE_BUILD_TYPE "));
                assertFalse(cmake.contains("set(CMAKE_CONFIGURATION_TYPES "));
                assertFalse(preset.contains("\"configuration\""));
            } else {
                assertTrue(cmake.contains("set(CMAKE_BUILD_TYPE Debug)"));
                assertTrue(preset.contains("\"configuration\": \"Debug\""));
            }
            assertTrue(preset.contains("\"COLOR\": \"" + request.build().getCmakeDefinitions().get("COLOR") + "\""));
        }
    }

    @Test
    void normalizesNamesWithinEachBackendAndIsolatesTheirOutputs() throws Exception {
        var sdk = library().jni("fastBuild", j -> j.android())
                .ffm("fastBuild", f -> { f.windows(); f.linux(); f.macos(); })
                .cpp("fast-build", c -> { c.web(); c.ios(); })
                .web("fast build", w -> w.cmake("-DCMAKE_BUILD_TYPE=Debug"));
        var plan = sdk.plan();
        var tasks = plan.requests().stream().map(LibraryPlan.Request::producerTask).toList();
        assertTrue(tasks.containsAll(List.of("jni_fast_build_android_x86_64_compile_shared",
                "ffm_fast_build_compile_shared", "cpp_fast_build_web_compile_static", "web_fast_build_compile_wasm")));
        assertEquals(tasks.size(), plan.requests().stream().map(LibraryPlan.Request::install).distinct().count());
        assertThrows(IllegalArgumentException.class, () -> sdk.jni("fast_build", j -> j.android()));
        for (String name : List.of("", " ", "../bad", "x:y")) {
            assertThrows(IllegalArgumentException.class, () -> sdk.web(name, w -> {}));
        }
        assertThrows(IllegalArgumentException.class, () -> sdk.cmake("not-a-definition"));
        assertThrows(IllegalArgumentException.class, () -> sdk.cmake("-DCMAKE_BUILD_TYPE=Debug)"));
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
        assertThrows(IllegalArgumentException.class, () -> NativeVariant.forClassifier("web-js"));
        assertThrows(IllegalArgumentException.class, () -> NativeVariant.forClassifier("web-js-static"));
    }

    @Test
    void webAndCppWebSelectIndependentWasmBuilds() throws Exception {
        var library = library().shared(s -> s.cppFlags("-Wall"));
        assertTrue(library.plan().requests().isEmpty());
        library.web(w -> w.cppFlags("-DADAPTER")).web();
        var web = library.plan();
        assertEquals(List.of(WEB), web.requests().stream().map(LibraryPlan.Request::variant).toList());
        assertTrue(web.payloads(CPP).isEmpty());
        assertEquals(List.of("wasm"), web.payloads(LibraryBackend.WEB).stream().map(LibraryPlan.Payload::classifier).toList());

        var cpp = library().cpp(c -> c.web()).plan();
        assertEquals(List.of(WEB_STATIC), cpp.requests().stream().map(LibraryPlan.Request::variant).toList());
        assertTrue(cpp.payloads(LibraryBackend.WEB).isEmpty());

        var both = library.cpp(c -> c.web(w -> w.cppFlags("-DGAME"))).plan();
        assertEquals(2, both.requests().size());
        for (var request : both.requests()) {
            String flags = request.build().describe();
            assertTrue(flags.contains("-Wall"));
            assertEquals(request.variant() == WEB, flags.contains("-DADAPTER"));
            assertEquals(request.variant() == WEB_STATIC, flags.contains("-DGAME"));
        }
    }

    @Test
    void symbolOverridesAreIndependentOfConfigurationAndBlockOrder() throws Exception {
        var sdk = library()
                .jni(j -> {
                    j.android(a -> a.debugSymbols(false));
                    j.windows(); j.linux(); j.macos();
                })
                .ffm(f -> {
                    f.shared(o -> o.debugSymbols(false));
                    f.windows(); f.linux(); f.macos();
                })
                .cpp(c -> {
                    c.ios(o -> o.debugSymbols(true));
                    c.android(); c.web();
                    c.shared(o -> o.debugSymbols(false));
                })
                .web(w -> w.customDebugSymbols())
                .shared(s -> s.debugSymbols(true));
        var plan = sdk.plan();
        String os = Builder.hostPlatform().split("-")[0];
        var jni = plan.request(plan.require(JNI, os, SHARED), null);
        var ffm = plan.request(plan.require(FFM, os, SHARED), null);
        assertEquals(DebugSymbols.FULL, jni.build().getDebugSymbols());
        assertEquals(DebugSymbols.NONE, ffm.build().getDebugSymbols());
        assertNotEquals(jni.install(), ffm.install());
        assertNotEquals(jni.producerTask(), ffm.producerTask());
        assertEquals(DebugSymbols.NONE, plan.request(plan.require(JNI, "android", SHARED), "arm64-v8a").build().getDebugSymbols());
        assertEquals(DebugSymbols.NONE, plan.request(plan.require(CPP, "android", STATIC), "x86_64").build().getDebugSymbols());
        assertEquals(DebugSymbols.FULL, plan.request(plan.require(CPP, "ios", STATIC), "arm64").build().getDebugSymbols());
        assertEquals(DebugSymbols.NONE, plan.request(plan.require(CPP, "web", WEB_STATIC), null).build().getDebugSymbols());
        assertEquals(DebugSymbols.TOOLCHAIN, plan.request(plan.require(LibraryBackend.WEB, "web", WEB), null).build().getDebugSymbols());
        assertEquals("", jni.build().getConfiguration());
        assertTrue(plan.describe().stream().anyMatch(line -> line.contains("debugSymbols=TOOLCHAIN")));
    }

    @Test
    void customSymbolsUseTheRequestedCompilerAndLinkerOptions() throws Exception {
        var sdk = library().debugSymbols(false).cpp(c -> {
            c.debugSymbols(true);
            c.ios(o -> {
                o.customDebugSymbols();
                o.cFlags("-gline-tables-only");
                o.cppFlags("-gdwarf-4");
                o.linkerFlags("-Wl,-map,library.map");
            });
        });
        var plan = sdk.plan();
        var request = plan.request(plan.require(CPP, "ios", STATIC), "arm64");
        var build = request.build();
        assertEquals(DebugSymbols.TOOLCHAIN, build.getDebugSymbols());
        build.generateCMake(sdk.getDirectory(), plan.generateBindings(), List.of(), request.project());
        String cmake = Files.readString(request.project().toPath().resolve("CMakeLists.txt"));
        assertFalse(cmake.contains("set(JP_DEBUG_SYMBOLS "));
        assertTrue(cmake.contains("list(APPEND jp_c_flags [=[-gline-tables-only]=])"));
        assertTrue(cmake.contains("list(APPEND jp_cxx_flags [=[-gdwarf-4]=])"));
        assertTrue(cmake.contains("add_link_options([=[-Wl,-map,library.map]=])"));
        assertEquals(DebugSymbols.TOOLCHAIN, library().customDebugSymbols().nativeBuild(SHARED).getDebugSymbols());
        assertEquals(DebugSymbols.NONE, library().debugSymbols(false).nativeBuild(SHARED_DEBUG).getDebugSymbols());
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
        var first = library().cppFlags(WEB, "-Wall").web();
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
        assertEquals("jni_compile_shared", jni.producerTask());
        assertEquals("ffm_compile_shared", ffm.producerTask());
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
    void removesOnlyOwnedAdapterFilesAndGeneratesOnlyTheWasmLoader() throws Exception {
        var sdk = library().jni(j -> j.windows());
        var output = sdk.generate().toPath();
        assertTrue(Files.isDirectory(output.resolve("jni")));
        for (String folder : new String[]{"cpp", "ffm", "web"}) assertFalse(Files.exists(output.resolve(folder)));
        Path handwritten = sdk.adapterSource(JNI).toPath().resolve("User.java");
        Files.writeString(handwritten, "// user");
        library().web().generate();
        assertTrue(ModuleJavaSources.ownedFiles("counter", sdk.adapterSource(JNI)).isEmpty());
        assertTrue(Files.exists(handwritten));
        assertFalse(Files.exists(output.resolve("jni")));
        assertFalse(Files.exists(output.resolve("web/loaders/js")));
        assertTrue(Files.isDirectory(output.resolve("web/loaders/wasm")));
    }

    @Test
    void reportsThreeWayComparisonWhenAnIncompatibleStandardIsSelected() throws Exception {
        var sdk = library().cppStandard(17).cpp(c -> { c.windows(); c.linux(); c.macos(); });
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
    void prepareWebRequiresWasmEvenWhenJavaScriptGlueIsPresent() throws Exception {
        var plan = library().web().plan();
        plan.generateBindings();
        var adapter = plan.artifacts().adapter(LibraryBackend.WEB, List.of()).write(root.resolve("counter-web.jar").toFile());
        var game = Builder.game(List.of(adapter));
        var install = Files.createDirectories(root.resolve("install/lib"));
        var glue = Files.writeString(install.resolve("counter.js"), "glue");
        var jsOnly = new LibraryArchive(List.of(new ArchiveInput(glue.toFile()))).write(root.resolve("legacy.jar").toFile());
        var output = root.resolve("app");
        var error = assertThrows(UncheckedIOException.class, () -> game.prepareWeb(List.of(jsOnly), output.toFile()));
        assertTrue(error.getMessage().contains("counter.wasm"));

        Files.writeString(install.resolve("counter.wasm"), "binary");
        var runtime = plan.nativeArchive(plan.require(LibraryBackend.WEB, "web", WEB), install.getParent().toFile())
                .write(root.resolve("counter-web-wasm.jar").toFile());
        game.prepareWeb(List.of(runtime), output.toFile());
        assertEquals("binary", Files.readString(output.resolve("counter.wasm")));
        assertEquals("glue", Files.readString(output.resolve("counter.js")));
        assertFalse(Files.readString(output.resolve("jparser.js")).contains("jpFormat"));
    }

    @Test
    void removesClassifiersOnlyWhenMarkedForThisLibraryAndVersion() throws Exception {
        var plan = library().web().plan();
        plan.generateBindings();
        var jars = Files.createDirectories(root.resolve("bindings/web/build/libs"));
        var jar = jars.resolve("counter-web-local-js.jar");
        var unmarked = jars.resolve("counter-web-local-private.jar");
        var other = jars.resolve("counter-web-previous-js.jar");
        new LibraryArchive(List.of()).classified("counter-web", "js").write(jar.toFile());
        Files.copy(jar, other);
        Files.writeString(unmarked, "handwritten");
        plan.generateBindings();
        assertFalse(Files.exists(jar));
        assertTrue(Files.isRegularFile(other));
        assertEquals("handwritten", Files.readString(unmarked));
    }
}
