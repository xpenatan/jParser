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

    private static void desktop(LibraryTargets.Desktop<?> target) {
        target.windows();
        target.linux();
        target.macos();
    }

    private static void android(NativeBuildOptions target) {
        target.architectures("arm64-v8a", "armeabi-v7a", "x86", "x86_64");
    }

    private static void ios(NativeBuildOptions target) {
        target.architectures("arm64", "simulator-arm64", "simulator-x86_64");
    }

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
    void bindingNamesAreRequiredAndNoBindingIsImplicit() throws Exception {
        var sdk = library();
        assertTrue(sdk.plan().tasks().isEmpty());
        assertTrue(sdk.plan().bindings().backends().isEmpty());
        assertTrue(sdk.nativeBuild(STATIC).getBackends().isEmpty());
        for (String name : List.of("", " ")) {
            assertThrows(IllegalArgumentException.class, () -> sdk.jni(name, j -> { j.cmake("-DBUILD_SHARED_LIBS=ON"); j.windows(o -> o.architectures("x86_64")); }));
            assertThrows(IllegalArgumentException.class, () -> sdk.ffm(name, f -> { f.cmake("-DBUILD_SHARED_LIBS=ON"); f.linux(o -> o.architectures("x86_64")); }));
            assertThrows(IllegalArgumentException.class, () -> sdk.cpp(name, c -> c.ios(LibraryPlanTest::ios)));
            assertThrows(IllegalArgumentException.class, () -> sdk.web(name, w -> {}));
        }
        assertThrows(IllegalArgumentException.class, () -> sdk.jni("one", j -> { j.cmake("-DBUILD_SHARED_LIBS=ON"); j.primaryArtifact(); j.android(LibraryPlanTest::android); })
                .jni("two", j -> { j.cmake("-DBUILD_SHARED_LIBS=ON"); j.primaryArtifact(); j.android(LibraryPlanTest::android); }).plan());
    }

    @Test
    void defaultsAbiButRequiresLinkageAndMobileArchitectures() throws Exception {
        var sdk = library();
        assertEquals(1, sdk.definition().abiMajor());
        assertThrows(IllegalArgumentException.class, () -> sdk.abiMajor(0));
        assertEquals(2, sdk.abiMajor(2).definition().abiMajor());
        var missingLinkage = library().jni("shared", j -> j.android(LibraryPlanTest::android));
        assertTrue(assertThrows(IllegalArgumentException.class, missingLinkage::plan).getMessage().contains("BUILD_SHARED_LIBS"));
        var missingArch = library().jni("android", f -> {
            f.cmake("-DBUILD_SHARED_LIBS=ON");
            f.android();
        });
        assertTrue(assertThrows(IllegalArgumentException.class, missingArch::plan).getMessage().contains("architectures"));
    }

    @Test
    void optionalProjectMetadataUsesBuilderConventions() throws Exception {
        var sdk = Builder.project(root.toFile(), "counter", "builder", null, "example", "Counter.hpp")
                .projectPublication("", null, null, "0.1.0");
        assertEquals("counter", sdk.definition().library());
        assertEquals(Builder.defaultFacade("counter"), sdk.definition().facade());
        assertEquals("counter_impl", sdk.nativeBuild(STATIC).getCmakeTarget());
        assertEquals("example:core:0.1.0", sdk.getPublication().coordinate(sdk.getPublication().apiArtifact()));
        assertEquals(List.of("x86_64", "aarch64"), Builder.defaultArchitectures("macos"));
        assertTrue(Builder.defaultArchitectures("android").isEmpty());
        var layout = new LibraryLayout(path -> null);
        layout.applyTo(sdk, new LibraryLayout.Module(root.toFile(), root.resolve("out").toFile()));
        var plan = sdk.plan();
        assertEquals(root.resolve("src/main/java").toFile(), plan.bindings().core());
        assertEquals(root.resolve("out/generated/web/java").toFile(), plan.bindings().roots().get(LibraryBackend.WEB));
    }

    @Test
    void sharedPlatformsOnlyConfigureSelectedTargets() throws Exception {
        var sdk = library().shared(s -> {
            s.cmake("-DORDER=library");
            s.linux(l -> l.cmake("-DORDER=linux"));
            s.macos(m -> m.architectures("aarch64"));
            s.android(a -> {
                a.architectures("arm64-v8a", "x86_64");
                a.cmake("-DANDROID_PLATFORM=android-26", "-DANDROID_ABI=@ARCH@");
            });
            s.ios(LibraryPlanTest::ios);
            s.web(w -> w.cmake("-DWEB_ONLY=yes"));
        });
        assertTrue(sdk.plan().tasks().isEmpty());
        sdk.jni("debug", j -> {
            j.cmake("-DBUILD_SHARED_LIBS=ON", "-DORDER=binding");
            desktop(j);
            j.android(a -> {
                a.architectures("x86_64");
                a.cmake("-DANDROID_PLATFORM=android-29");
            });
        });
        sdk.jni("release", j -> {
            j.cmake("-DBUILD_SHARED_LIBS=ON");
            j.macos(m -> m.architectures("x86_64", "aarch64"));
            j.android();
        });
        var tasks = sdk.plan().tasks();
        assertEquals(Set.of("jni_windows_x64_debug", "jni_linux_x64_debug", "jni_macos_arm64_debug",
                "jni_android_debug", "jni_macos_x64_release", "jni_macos_arm64_release", "jni_android_release"),
                tasks.stream().map(LibraryTask::name).collect(java.util.stream.Collectors.toSet()));
        for (var task : tasks) {
            boolean debug = task.blockName().equals("debug");
            if (task.platform().equals("android")) assertEquals(debug ? 1 : 2, task.requests().size());
            for (var request : task.requests()) {
                var options = request.build().getCmakeDefinitions();
                assertFalse(options.containsKey("WEB_ONLY"));
                if (debug) assertEquals("binding", options.get("ORDER"));
                if (task.platform().equals("android")) {
                    assertEquals(debug ? "android-29" : "android-26", options.get("ANDROID_PLATFORM"));
                    assertEquals(request.platform(), "android-" + options.get("ANDROID_ABI"));
                }
            }
        }
    }

    @Test
    void replacesRemovesAndResetsInheritedOptionsWithoutLeakingToOtherPlatforms() throws Exception {
        var sdk = library().cmake("-G", "Ninja", "-DCMAKE_CXX_STANDARD=20", "-DKEEP=yes").cppFlags("-DTEST=1");
        sdk.cpp("archive", cpp -> {
            cpp.cmake("-DBUILD_SHARED_LIBS=OFF");
            cpp.windows(w -> {
                w.cmake("-U", "KEEP", "-DCMAKE_CXX_STANDARD=23", "-DEMPTY=");
                w.cmakeLists();
            });
            cpp.linux(l -> {
                l.clearCmake();
                l.cmake("-DBUILD_SHARED_LIBS=OFF");
            });
            cpp.macos();
            cpp.android(a -> a.architecture("x86_64", "-U", "CMAKE_CXX_STANDARD"));
        });
        var plan = sdk.plan();
        for (var task : plan.tasks()) {
            var request = task.requests().get(0);
            var defs = request.build().getCmakeDefinitions();
            var project = plan.generateProjects(List.of(request)).get(0).toPath();
            var cmake = Files.readString(project.resolve("CMakeLists.txt"));
            var preset = Files.readString(project.resolve("CMakePresets.json"));
            assertTrue(cmake.contains("-DTEST=1"));
            assertEquals(!task.platform().equals("windows"), cmake.contains(Builder.DEFAULT_CMAKE_HEADER));
            switch (task.platform()) {
                case "windows" -> {
                    assertEquals("23", defs.get("CMAKE_CXX_STANDARD"));
                    assertEquals("", defs.get("EMPTY"));
                    assertFalse(preset.contains("KEEP"));
                }
                case "linux" -> {
                    assertEquals(Map.of("BUILD_SHARED_LIBS", "OFF"), defs);
                    assertFalse(preset.contains("generator"));
                }
                case "macos" -> {
                    assertEquals("20", defs.get("CMAKE_CXX_STANDARD"));
                    assertEquals("yes", defs.get("KEEP"));
                }
                case "android" -> assertFalse(defs.containsKey("CMAKE_CXX_STANDARD"));
            }
        }
        assertThrows(IllegalArgumentException.class, () -> sdk.cmake("-U", "*"));
        assertThrows(IllegalArgumentException.class, () -> sdk.cmake("-U"));
        assertThrows(IllegalArgumentException.class, () -> library().jni("test", j -> {
            j.cmake("-DBUILD_SHARED_LIBS=ON");
            j.windows(NativeBuildOptions::clearCmake);
        }).plan());
    }

    @Test
    void globalAndBindingSettingsCanBeRemovedAndReapplied() throws Exception {
        var sdk = library().cmake("-U", "CMAKE_CXX_STANDARD").cmake("-DTRY=1").clearCmake()
                .cmake("-DTRY=2").jni("plain", j -> {
                    j.cmake("-U", "TRY");
                    j.cmake("-DBUILD_SHARED_LIBS=ON");
                    j.windows(w -> w.cmake("-DTRY=3"));
                    j.linux();
                });
        for (var task : sdk.plan().tasks()) {
            var defs = task.requests().get(0).build().getCmakeDefinitions();
            assertFalse(defs.containsKey("CMAKE_CXX_STANDARD"));
            assertEquals(task.platform().equals("windows") ? "3" : null, defs.get("TRY"));
        }
    }

    @Test
    void exposesOnlyExplicitLinkageAndBridgeSelections() throws Exception {
        var plan = library().jni("shared", j -> {
            j.cmake("-DBUILD_SHARED_LIBS=OFF");
            desktop(j);
        }).ffm("shared", f -> {
            f.cmake("-DBUILD_SHARED_LIBS=OFF");
            desktop(f);
        }).cpp("plain", c -> {
            c.cmake("-DBUILD_SHARED_LIBS=OFF");
            desktop(c);
            c.ios(o -> { ios(o); o.cmake("-DBUILD_SHARED_LIBS=ON"); });
            c.web(o -> o.cmake("-DBUILD_SHARED_LIBS=ON"));
        }).cpp("combined", c -> {
            c.cmake("-DBUILD_SHARED_LIBS=OFF");
            c.shared(o -> o.includeBridge(JNI, FFM));
            desktop(c);
        }).plan();
        String os = Builder.hostPlatform().split("-")[0];
        for (var backend : List.of(JNI, FFM)) {
            var request = plan.request(plan.require(backend, "shared", os, STATIC), null);
            assertEquals(Builder.hostPlatform() + "-static-shared", request.classifier(backend));
            assertEquals(Set.of(backend), request.build().getBackends());
        }
        assertEquals(Set.of(CPP), plan.request(plan.require(CPP, "plain", os, STATIC), null).build().getBackends());
        assertEquals(Set.of(CPP, JNI, FFM), plan.request(plan.require(CPP, "combined", os, STATIC), null).build().getBackends());
        assertEquals("web-shared-plain", plan.request(plan.require(CPP, "plain", "web", WEB_SHARED), null).classifier(CPP));
        plan.require(CPP, "plain", "ios", SHARED);
    }

    @Test
    void moreSpecificCmakeOptionsOverrideTheLibrary() throws Exception {
        var sdk = library().cmake("-DCMAKE_CXX_STANDARD=17").cpp("mobile", cpp -> {
            cpp.cmake("-DBUILD_SHARED_LIBS=OFF");
            cpp.android(o -> {
                o.cmake("-DCMAKE_CXX_STANDARD=20");
                o.architecture("arm64-v8a", "-DCMAKE_CXX_STANDARD=23");
                o.architectures("x86_64");
            });
        });
        var plan = sdk.plan();
        var target = plan.require(CPP, "mobile", "android", STATIC);
        assertEquals("23", plan.request(target, "arm64-v8a").build().getCmakeDefinitions().get("CMAKE_CXX_STANDARD"));
        assertEquals("20", plan.request(target, "x86_64").build().getCmakeDefinitions().get("CMAKE_CXX_STANDARD"));
    }

    @Test
    void directGenerationHonorsTheExactAdapterMap() throws Exception {
        var sdk = library();
        var core = root.resolve("core").toFile();
        var output = root.resolve("direct").toFile();
        LibraryBindings.generate(sdk.getDirectory(), sdk.definition(), sdk.getPublication(), output, core);
        for (var adapter : List.of("jni", "ffm", "cpp", "web")) assertFalse(Files.exists(output.toPath().resolve(adapter)));
        LibraryBindings.generate(sdk.getDirectory(), sdk.definition(), sdk.getPublication(), output, core,
                Map.of(JNI, root.resolve("jni").toFile()));
        assertTrue(new File(output, "jni/cpp/counter_jni.cpp").isFile());
        assertFalse(new File(output, "cpp").exists());
    }

    @Test
    void passesCmakeDeclarationsAndGeneratorThroughVerbatim() throws Exception {
        var sdk = library().cmakeLists("cmake_minimum_required(VERSION 3.21)", "project(sample LANGUAGES CXX)")
                .cmake("-G", "Unix Makefiles", "-DCMAKE_CXX_STANDARD=23")
                .cppFlags("-DSAMPLE_FEATURE=1").cpp("test", c -> {
                    c.cmake("-DBUILD_SHARED_LIBS=OFF");
                    desktop(c);
                });
        var description = sdk.plan().describe();
        assertEquals(description, String.join("\n", description).lines().toList());
        var project = sdk.generateCMake(STATIC).toPath();
        String cmake = Files.readString(project.resolve("CMakeLists.txt"));
        assertTrue(cmake.contains("cmake_minimum_required(VERSION 3.21)\nproject(sample LANGUAGES CXX)"));
        assertFalse(cmake.contains("project(jparser_binding"));
        assertTrue(cmake.contains("set(CMAKE_CXX_STANDARD [=[23]=] CACHE STRING"));
        assertTrue(cmake.contains("list(APPEND jp_cxx_flags [=[-DSAMPLE_FEATURE=1]=])"));
        assertFalse(cmake.contains("set(CMAKE_GENERATOR"));
        assertTrue(Files.readString(project.resolve("CMakePresets.json")).contains("\"generator\": \"Unix Makefiles\""));
        assertThrows(IllegalArgumentException.class, () -> sdk.cmake("-G"));
        assertThrows(IllegalArgumentException.class, () -> sdk.cmake("-G", " "));
    }

    @Test
    void sdkPathsAreOptInAndCanBeOverriddenOrRemoved() {
        var android = new NativeBuildOptions();
        android.androidNdkToolchain();
        String ndk = System.getenv("ANDROID_NDK_HOME");
        if (ndk == null || ndk.isBlank()) {
            assertTrue(android.cmake.isEmpty());
        } else {
            assertEquals(Map.of("CMAKE_TOOLCHAIN_FILE",
                    Path.of(ndk, "build/cmake/android.toolchain.cmake").toString().replace('\\', '/')), android.cmake);
        }
        android.cmake("-DCMAKE_TOOLCHAIN_FILE=custom.cmake");
        assertEquals(Map.of("CMAKE_TOOLCHAIN_FILE", "custom.cmake"), android.cmake);

        var web = new NativeBuildOptions();
        web.emscriptenToolchain();
        assertFalse(web.cmake.containsKey("JP_WEBIDL_BINDER"));
        assertThrows(IllegalArgumentException.class, () -> web.webIdlBinder(" "));
        web.webIdlBinder("python3");
        String sdk = System.getenv("EMSDK");
        if (sdk == null || sdk.isBlank()) {
            assertTrue(web.cmake.isEmpty());
        } else {
            String em = Path.of(sdk, "upstream/emscripten").toString().replace('\\', '/');
            assertEquals(Map.of("CMAKE_TOOLCHAIN_FILE", em + "/cmake/Modules/Platform/Emscripten.cmake",
                    "JP_WEBIDL_BINDER", em + "/tools/webidl_binder.py", "JP_WEBIDL_PYTHON", "python3"), web.cmake);
        }
        web.cmake("-U", "JP_WEBIDL_BINDER", "-U", "JP_WEBIDL_PYTHON");
        assertFalse(web.cmake.containsKey("JP_WEBIDL_BINDER"));
        assertFalse(web.cmake.containsKey("JP_WEBIDL_PYTHON"));
    }

    @Test
    void defaultHeaderAndStandardApplyWithoutAdditionalCompilerOrLinkerPolicy() throws Exception {
        var sdk = library().jni("debug", j -> { j.cmake("-DBUILD_SHARED_LIBS=ON"); j.android(LibraryPlanTest::android); })
                .ffm("release", f -> { f.cmake("-DBUILD_SHARED_LIBS=ON"); desktop(f); })
                .cpp("test", c -> { c.cmake("-DBUILD_SHARED_LIBS=OFF"); c.ios(LibraryPlanTest::ios); c.web(); })
                .web("small", w -> {});
        var plan = sdk.plan();
        for (var request : plan.requests()) {
            assertEquals(request.variant() == WEB ? Map.of("CMAKE_CXX_STANDARD", "17") : Map.of("CMAKE_CXX_STANDARD", "17", "BUILD_SHARED_LIBS", request.backends().contains(CPP) ? "OFF" : "ON"),
                    request.build().getCmakeDefinitions());
            assertEquals("", request.build().getConfiguration());
            if (request.platform().startsWith("android-")) continue;
            var project = request.mobile() ? plan.generateProjects(List.of(request)).get(0).toPath()
                    : sdk.generateCMake(request.variant()).toPath();
            assertEquals(request.project().toPath(), project);
            if (!request.mobile()) {
                assertEquals(request.install(), sdk.nativeInstallDirectory(request.variant()));
                assertEquals(request.work(), sdk.nativeWorkDirectory(request.variant()));
            }
            var flags = Files.readString(project.resolve("CMakeLists.txt"));
            var presets = Files.readString(project.resolve("CMakePresets.json"));
            assertTrue(flags.contains("cmake_minimum_required(VERSION 3.20)\nproject(jparser_binding LANGUAGES C CXX)"));
            assertTrue(presets.contains("\"CMAKE_CXX_STANDARD\": \"17\""));
            for (String setting : List.of("CMAKE_BUILD_TYPE", "CMAKE_CXX_STANDARD_REQUIRED", "CMAKE_CONFIGURATION_TYPES",
                    "CMAKE_INSTALL_RPATH", "CMAKE_POSITION_INDEPENDENT_CODE",
                    "set(CMAKE_TOOLCHAIN_FILE", "set(CMAKE_OSX_SYSROOT", "set(CMAKE_OSX_ARCHITECTURES", "set(JP_WEBIDL_BINDER",
                    "CMAKE_OSX_DEPLOYMENT_TARGET", "CODE_SIGNING_ALLOWED", "-pthread", "-fexceptions",
                    "-fwasm-exceptions", "-sEXPORTED_FUNCTIONS", "-sMODULARIZE", "--no-entry")) {
                assertFalse(flags.contains(setting) || presets.contains(setting), setting);
            }
            assertFalse(presets.contains("\"generator\""));
        }
    }

    @Test
    void exportsOnlyRequestedGeneratorAndAndroidSettings() throws Exception {
        var plan = library().jni("mobile", j -> { j.cmake("-DBUILD_SHARED_LIBS=ON");
            j.cmake("-DCMAKE_TOOLCHAIN_FILE=custom.cmake");
            j.android(o -> {
                android(o);
                o.cmake("-DANDROID_ABI=@ARCH@");
                o.cmake("-G", "Ninja");
                o.cmake("-DANDROID_PLATFORM=android-30", "-DANDROID_STL=c++_shared");
            });
        }).plan();
        var request = plan.request(plan.require(JNI, "mobile", "android", SHARED), "arm64-v8a");
        var project = plan.generateProjects(List.of(request)).get(0).toPath();
        String preset = Files.readString(project.resolve("CMakePresets.json"));
        String cmake = Files.readString(project.resolve("CMakeLists.txt"));
        for (String setting : List.of("custom.cmake", "Ninja", "android-30", "c++_shared")) {
            assertTrue(preset.contains(setting), setting);
        }
        assertTrue(cmake.contains("arm64-v8a"));
        assertFalse(cmake.contains("CMAKE_MAKE_PROGRAM"));
        assertTrue(cmake.contains("set(CMAKE_TOOLCHAIN_FILE [=[custom.cmake]=] CACHE STRING"));
        assertFalse(cmake.contains(" FORCE)"));
    }

    @Test
    void isolatesAppleProjectsAndPinsTheRequestedArchitectureBeforeProjectInitialization() throws Exception {
        var sdk = library().cpp("local", c -> c.ios(o -> {
            o.cmake("-DBUILD_SHARED_LIBS=OFF");
            o.architecture("arm64", "-DCMAKE_OSX_ARCHITECTURES=arm64", "-DCMAKE_OSX_SYSROOT=iphoneos");
            o.architecture("simulator-arm64", "-DCMAKE_OSX_ARCHITECTURES=arm64", "-DCMAKE_OSX_SYSROOT=iphonesimulator");
            o.architecture("simulator-x86_64", "-DCMAKE_OSX_ARCHITECTURES=x86_64", "-DCMAKE_OSX_SYSROOT=iphonesimulator");
        }));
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
        sdk.cpp("local", cpp -> {
            cpp.primaryArtifact();
            cpp.cmake("-DBUILD_SHARED_LIBS=OFF");
            desktop(cpp);
            cpp.android(LibraryPlanTest::android);
            cpp.ios(LibraryPlanTest::ios);
            cpp.web();
        });
        sdk.cpp("dynamic", cpp -> {
            cpp.primaryArtifact();
            cpp.cmake("-DBUILD_SHARED_LIBS=ON");
            desktop(cpp);
        });
        sdk.jni("local", j -> { j.cmake("-DBUILD_SHARED_LIBS=ON"); j.primaryArtifact(); desktop(j); j.android(LibraryPlanTest::android); });
        sdk.ffm("local", f -> { f.cmake("-DBUILD_SHARED_LIBS=ON"); f.primaryArtifact(); desktop(f); });
        sdk.web("local", w -> w.primaryArtifact());
        var plan = sdk.plan();
        assertEquals(17, plan.targets().size());
        assertEquals(14, plan.targets().stream().map(t -> t.backend() + "." + t.platform()).distinct().count());
        assertEquals(plan.describe(), sdk.plan().describe());
        assertTrue(plan.describe().contains("target web.local WEB"));
        assertTrue(plan.describe().stream().anyMatch(line -> line.startsWith("archive counter-cpp:web-static ")));
        assertFalse(Files.exists(root.resolve("builder/build")));
        assertEquals(Set.of(JNI, FFM, CPP, LibraryBackend.WEB), plan.bindings().backends());
        for (var request : plan.requests()) {
            assertEquals("", request.build().getConfiguration(), request::label);
        }
        assertEquals("wasm-standalone", plan.request(plan.require(LibraryBackend.WEB, "local", "web", WEB), null).classifier(LibraryBackend.WEB));
        var tasks = plan.requests().stream().map(LibraryPlan.Request::producerTask).toList();
        assertEquals(tasks.size(), Set.copyOf(tasks).size());
        assertTrue(tasks.stream().noneMatch(name -> name.startsWith("shared_")));
        assertTrue(tasks.containsAll(List.of("jni_local_compile_shared", "cpp_local_compile", "cpp_local_web_compile",
                "jni_local_android_arm64_v8a_compile_shared", "cpp_local_ios_simulator_x86_64_compile", "web_local_compile_wasm")));
        for (var backend : plan.bindings().backends()) {
            for (var payload : plan.payloads(backend)) assertTrue(tasks.contains(payload.producerTask()));
        }
        assertEquals(4, plan.requests().stream().filter(r -> r.mobile() && r.backends().contains(JNI)).count());
        assertEquals(3, plan.requests().stream().filter(r -> r.platform().startsWith("ios-")).count());
        for (var request : plan.requests()) {
            assertEquals(1, request.backends().size());
            var backend = request.backends().iterator().next();
            assertTrue(plan.payloads(backend).stream().anyMatch(payload -> payload.producerTask().equals(request.producerTask())));
        }
        assertEquals("web-static", plan.request(plan.require(CPP, "local", "web", WEB_STATIC), null).classifier(CPP));
        assertEquals("android-arm64-v8a", plan.request(plan.require(JNI, "local", "android", SHARED), "arm64-v8a").platform());
        assertThrows(IllegalArgumentException.class, () -> plan.require(JNI, "local", "ios", SHARED));
        assertThrows(IllegalArgumentException.class, () -> plan.require(CPP, "local", "android", SHARED));
        assertThrows(UnsupportedOperationException.class, () -> plan.targets().clear());
    }

    @Test
    void exposesOnlySelectedCompanionsAndAggregatesArchitectures() throws Exception {
        var plan = library()
                .jni("local", j -> { j.cmake("-DBUILD_SHARED_LIBS=ON"); desktop(j); j.android(LibraryPlanTest::android); })
                .ffm("local", f -> { f.cmake("-DBUILD_SHARED_LIBS=ON"); f.generateTask(true); desktop(f); })
                .jni("fastMath", j -> { j.cmake("-DBUILD_SHARED_LIBS=ON"); j.generateTask(true); j.android(LibraryPlanTest::android); })
                .cpp("local", c -> { c.generateTask(true); c.cmake("-DBUILD_SHARED_LIBS=OFF"); c.web(); c.ios(LibraryPlanTest::ios); })
                .web("local", w -> w.generateTask(true))
                .web("small", w -> {})
                .plan();
        var tasks = plan.tasks().stream().collect(java.util.stream.Collectors.toMap(LibraryTask::name, t -> t));
        var jni = tasks.get(LibraryTask.desktopName("jni", "local"));
        var ffm = tasks.get(LibraryTask.desktopName("ffm", "local"));
        assertEquals("jparser_jni_" + jni.platform(), jni.group());
        assertEquals("jparser_ffm_" + ffm.platform(), ffm.group());
        assertNotEquals(jni.requests(), ffm.requests());
        assertFalse(jni.generateTask());
        assertTrue(ffm.generateTask());
        assertFalse(tasks.get("jni_android_local").generateTask());
        var android = tasks.get("jni_android_fast_math");
        assertEquals("jparser_jni_android", android.group());
        assertEquals("jni_android_fast_math_generate", android.generateName());
        assertEquals(4, android.select(null, null).size());
        assertEquals("android-arm64-v8a", android.select("arm64-v8a", null).get(0).platform());
        assertThrows(IllegalArgumentException.class, () -> android.select("arm64", null));
        assertEquals("jparser_cpp_web", tasks.get("cpp_web_local").group());
        assertEquals("jparser_web", tasks.get("web_wasm_local").group());
        assertTrue(tasks.get("web_wasm_local").generateTask());
        assertFalse(tasks.get("web_wasm_small").generateTask());
        var ios = tasks.get("cpp_ios_local");
        assertEquals("jparser_cpp_ios", ios.group());
        assertEquals(3, ios.requests().size());
        assertEquals(1, ios.select(null, "ios-simulator-arm64").size());
        assertThrows(IllegalArgumentException.class, () -> ios.select(null, "ios-unknown"));
        assertEquals(Builder.hostPlatform().startsWith("macos-"), ios.requests().get(0).build().hostRequirement() == null);
        for (String desktop : List.of("windows_x64", "linux_x64", "macos_arm64", "macos_x64")) {
            assertFalse(tasks.get("jni_" + desktop + "_local").generateTask());
            assertTrue(tasks.get("ffm_" + desktop + "_local").generateTask());
            assertFalse(tasks.containsKey("cpp_" + desktop + "_local"));
        }
    }

    @Test
    void exportBothLinkagesWithoutOptInOrNativeCompilation() throws Exception {
        var plan = library().cpp("looks_static", c -> {
            c.cmake("-DBUILD_SHARED_LIBS=ON");
            desktop(c);
        }).cpp("looks_shared", c -> {
            c.cmake("-DBUILD_SHARED_LIBS=OFF");
            desktop(c);
        }).plan();
        assertEquals(2, plan.requests().size());
        assertEquals(2, plan.payloads(CPP).size());
        var platform = Builder.hostPlatform().split("-")[0];
        plan.require(CPP, "looks_static", platform, SHARED);
        plan.require(CPP, "looks_shared", platform, STATIC);
        var foreign = plan.tasks().stream().filter(t -> t.requests().get(0).foreignDesktop()).toList();
        assertFalse(foreign.isEmpty());
        for (var desktop : foreign) {
            for (var request : desktop.requests()) {
                assertEquals(request.platform(), request.build().hostRequirement());
                assertTrue(request.project().getName().startsWith(request.platform() + "-"));
                assertFalse(plan.requests().contains(request));
                var error = assertThrows(IllegalStateException.class, () -> plan.buildNative(request, root.toFile(), List.of()));
                assertTrue(error.getMessage().contains("requires " + request.platform()));
            }
            assertFalse(desktop.generateTask());
            assertEquals(1, desktop.requests().size());
            var projects = plan.generateProjects(desktop.requests());
            assertEquals(1, projects.size());
            for (var project : projects) {
                assertTrue(new File(project, "CMakeLists.txt").isFile());
                assertTrue(new File(project, "CMakePresets.json").isFile());
            }
            for (var request : desktop.requests()) {
                assertFalse(request.install().exists());
                assertFalse(request.work().exists());
            }
        }
    }

    @Test
    void rejectsCompanionNameCollisions() throws Exception {
        var sdk = library().jni("local", j -> { j.cmake("-DBUILD_SHARED_LIBS=ON"); j.generateTask(true); j.android(LibraryPlanTest::android); })
                .jni("local_generate", j -> { j.cmake("-DBUILD_SHARED_LIBS=ON"); j.android(LibraryPlanTest::android); });
        assertTrue(assertThrows(IllegalArgumentException.class, sdk::plan).getMessage().contains("_generate"));
    }

    @Test
    void namedBlocksAreIndependentOfBuildTypeAndShareOnlyGeneratedJava() throws Exception {
        var sdk = library().cmake("-DCOLOR=blue");
        sdk.jni("local", j -> { j.cmake("-DBUILD_SHARED_LIBS=ON"); j.primaryArtifact(); desktop(j); });
        sdk.jni("debug", j -> { j.cmake("-DBUILD_SHARED_LIBS=ON"); desktop(j); });
        sdk.jni("release", j -> { j.cmake("-DBUILD_SHARED_LIBS=ON");
            j.cmake("-DCMAKE_BUILD_TYPE=Debug", "-DCOLOR=green");
            j.shared(s -> s.cppFlags("-DTRACE=1"));
            desktop(j);
            j.android(a -> { android(a); a.cmake("-DCOLOR=red", "-DCMAKE_BUILD_TYPE=RelWithDebInfo"); });
        });
        var plan = sdk.plan();
        String host = Builder.hostPlatform();
        String os = host.split("-")[0];
        var plain = plan.request(plan.require(JNI, "local", os, SHARED), null);
        var debug = plan.request(plan.require(JNI, "debug", os, SHARED), null);
        var release = plan.request(plan.require(JNI, "release", os, SHARED), null);
        var android = plan.request(plan.require(JNI, "release", "android", SHARED), "arm64-v8a");
        assertEquals(Set.of(JNI), plan.bindings().backends());
        assertEquals("", debug.build().getConfiguration());
        assertEquals("Debug", release.build().getConfiguration());
        assertEquals("RelWithDebInfo", android.build().getConfiguration());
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
            for (var option : List.of("/Z7", "/DEBUG:", "-g0", "add_compile_options(-g)", "--strip-debug",
                    "dsymutil", "TARGET_PDB_FILE", "CMAKE_MSVC_DEBUG_INFORMATION_FORMAT")) {
                assertFalse(cmake.contains(option), option);
            }
            assertTrue(cmake.contains("set(CMAKE_CXX_STANDARD [=[17]=]"));
            assertFalse(cmake.contains("set(CMAKE_CXX_STANDARD_REQUIRED "));
            var preset = Files.readString(project.resolve("CMakePresets.json"));
            if (request == debug) {
                assertFalse(cmake.contains("set(CMAKE_BUILD_TYPE "));
                assertFalse(cmake.contains("set(CMAKE_CONFIGURATION_TYPES "));
                assertFalse(preset.contains("\"configuration\""));
            } else {
                assertTrue(cmake.contains("set(CMAKE_BUILD_TYPE [=[Debug]=] CACHE STRING"));
                assertTrue(preset.contains("\"configuration\": \"Debug\""));
            }
            assertTrue(preset.contains("\"COLOR\": \"" + request.build().getCmakeDefinitions().get("COLOR") + "\""));
        }
    }

    @Test
    void normalizesNamesWithinEachBackendAndIsolatesTheirOutputs() throws Exception {
        var sdk = library().jni("fastBuild", j -> { j.cmake("-DBUILD_SHARED_LIBS=ON"); j.android(LibraryPlanTest::android); })
                .ffm("fastBuild", f -> { f.cmake("-DBUILD_SHARED_LIBS=ON"); desktop(f); })
                .cpp("fast-build", c -> { c.cmake("-DBUILD_SHARED_LIBS=OFF"); c.web(); c.ios(LibraryPlanTest::ios); })
                .web("fast build", w -> w.cmake("-DCMAKE_BUILD_TYPE=Debug"));
        var plan = sdk.plan();
        var tasks = plan.requests().stream().map(LibraryPlan.Request::producerTask).toList();
        assertTrue(tasks.containsAll(List.of("jni_fast_build_android_x86_64_compile_shared",
                "ffm_fast_build_compile_shared", "cpp_fast_build_web_compile", "web_fast_build_compile_wasm")));
        assertEquals(tasks.size(), plan.requests().stream().map(LibraryPlan.Request::install).distinct().count());
        assertThrows(IllegalArgumentException.class, () -> sdk.jni("fast_build", j -> { j.cmake("-DBUILD_SHARED_LIBS=ON"); j.android(LibraryPlanTest::android); }));
        for (String name : List.of("", " ", "../bad", "x:y")) {
            assertThrows(IllegalArgumentException.class, () -> sdk.web(name, w -> {}));
        }
        assertThrows(IllegalArgumentException.class, () -> sdk.cmake("not-a-definition"));
        assertThrows(IllegalArgumentException.class, () -> sdk.cmake("-DCMAKE_BUILD_TYPE=Debug)"));
    }

    @Test
    void resolvesConsumerTargetsBeforeResolvingArchives() {
        assertEquals(List.of(STATIC, SHARED),
                GameBuilder.cppVariants(Builder.hostPlatform(), List.of(STATIC, SHARED), Map.of("external", "shared")));
        assertEquals(List.of(STATIC), GameBuilder.cppVariants("android-x86_64", List.of(STATIC), Map.of()));
        assertEquals(List.of(STATIC), GameBuilder.cppVariants("ios-simulator-arm64", List.of(STATIC), Map.of()));
        assertEquals(List.of(WEB_STATIC), GameBuilder.cppVariants("web", List.of(WEB_STATIC), Map.of("math", "static")));
        for (String platform : List.of("ios-arm64", "ios-simulator-x86_64", "web")) {
            var error = assertThrows(IllegalArgumentException.class, () ->
                    GameBuilder.cppVariants(platform, List.of(WEB), Map.of("math", "shared")));
            assertTrue(error.getMessage().contains(platform));
        }
        assertThrows(IllegalArgumentException.class, () -> GameBuilder.cppVariants("web", List.of(WEB_STATIC), Map.of("math", "unknown")));
        for (String invalid : List.of("android-", "ios", "js", "wasm"))
            assertThrows(IllegalArgumentException.class, () -> GameBuilder.cppVariants(invalid, List.of(STATIC), Map.of()));
        assertThrows(IllegalArgumentException.class, () -> NativeVariant.forClassifier("web-js"));
        assertThrows(IllegalArgumentException.class, () -> NativeVariant.forClassifier("web-js-static"));
    }

    @Test
    void webAndCppWebSelectIndependentWasmBuilds() throws Exception {
        var library = library().shared(s -> s.cppFlags("-Wall"));
        assertTrue(library.plan().requests().isEmpty());
        library.web("local", w -> { w.primaryArtifact(); w.cppFlags("-DADAPTER"); });
        var web = library.plan();
        assertEquals(List.of(WEB), web.requests().stream().map(LibraryPlan.Request::variant).toList());
        assertTrue(web.payloads(CPP).isEmpty());
        assertEquals(List.of("wasm-standalone"), web.payloads(LibraryBackend.WEB).stream().map(LibraryPlan.Payload::classifier).toList());

        var cpp = library().cpp("local", c -> c.web(o -> o.cmake("-DBUILD_SHARED_LIBS=OFF"))).plan();
        assertEquals(List.of(WEB_STATIC), cpp.requests().stream().map(LibraryPlan.Request::variant).toList());
        assertTrue(cpp.payloads(LibraryBackend.WEB).isEmpty());

        var both = library.cpp("local", c -> c.web(w -> { w.cmake("-DBUILD_SHARED_LIBS=OFF"); w.cppFlags("-DGAME"); })).plan();
        assertEquals(2, both.requests().size());
        for (var request : both.requests()) {
            String flags = request.build().describe();
            assertTrue(flags.contains("-Wall"));
            assertEquals(request.variant() == WEB, flags.contains("-DADAPTER"));
            assertEquals(request.variant() == WEB_STATIC, flags.contains("-DGAME"));
        }
    }

    @Test
    void explicitCompilerFlagsStayOnTheSelectedBindingAndPlatform() throws Exception {
        var plan = library()
                .jni("local", j -> { j.cmake("-DBUILD_SHARED_LIBS=ON"); j.android(o -> { android(o); o.cppFlags("-gline-tables-only"); }); })
                .cpp("local", c -> c.android(o -> { android(o); o.cmake("-DBUILD_SHARED_LIBS=ON"); }))
                .plan();
        var jni = plan.request(plan.require(JNI, "local", "android", SHARED), "arm64-v8a");
        var cpp = plan.request(plan.require(CPP, "local", "android", SHARED), "arm64-v8a");
        assertNotEquals(jni.install(), cpp.install());
        assertNotEquals(jni.producerTask(), cpp.producerTask());
        assertTrue(jni.build().describe().contains("-gline-tables-only"));
        assertFalse(cpp.build().describe().contains("-gline-tables-only"));
    }

    @Test
    void exportsExplicitCompilerAndLinkerOptionsUnchanged() throws Exception {
        var sdk = library().cpp("local", c -> c.ios(o -> {
            ios(o);
            o.cmake("-DBUILD_SHARED_LIBS=OFF");
            o.cFlags("-gline-tables-only");
            o.cppFlags("-gdwarf-4");
            o.linkerFlags("-Wl,-map,library.map");
        }));
        var plan = sdk.plan();
        var request = plan.request(plan.require(CPP, "local", "ios", STATIC), "arm64");
        var project = plan.generateProjects(List.of(request)).get(0);
        String cmake = Files.readString(project.toPath().resolve("CMakeLists.txt"));
        assertTrue(cmake.contains("list(APPEND jp_c_flags [=[-gline-tables-only]=])"));
        assertTrue(cmake.contains("list(APPEND jp_cxx_flags [=[-gdwarf-4]=])"));
        assertTrue(cmake.contains("add_link_options([=[-Wl,-map,library.map]=])"));
    }

    @Test
    void requiresAnExplicitLinkageAndValidatesPlatformSupport() throws Exception {
        var sdk = library().shared(b -> b.cppFlags("-DVERSION=1"));
        assertTrue(sdk.plan().requests().isEmpty());
        sdk.cpp("local", c -> { c.windows(o -> o.architectures("x86_64")); c.macos(o -> o.architectures("x86_64", "aarch64")); c.linux(o -> o.architectures("x86_64")); });
        assertTrue(assertThrows(IllegalArgumentException.class, sdk::plan).getMessage().contains("BUILD_SHARED_LIBS"));
        var invalid = library().cpp("release_static", c -> { c.cmake("-DBUILD_SHARED_LIBS=maybe"); c.windows(o -> o.architectures("x86_64")); });
        assertThrows(IllegalArgumentException.class, invalid::plan);
        sdk = library().cpp("local", c -> c.web(t -> t.cmake("-DBUILD_SHARED_LIBS=ON")));
        assertEquals(WEB_SHARED, sdk.plan().requests().get(0).variant());
    }

    @Test
    void rejectsAmbiguousLegacyVariantOptionsInEitherOrder() throws Exception {
        var first = library().cppFlags(WEB, "-Wall").web("local", w -> w.primaryArtifact());
        var last = library().jni("local", j -> { j.cmake("-DBUILD_SHARED_LIBS=ON"); j.windows(o -> o.architectures("x86_64")); }).nativeBuild(n -> n.platform("windows", p -> p.cppFlags("/W4")));
        assertTrue(assertThrows(IllegalArgumentException.class, first::plan).getMessage().contains("web"));
        assertTrue(assertThrows(IllegalArgumentException.class, last::plan).getMessage().contains("windows"));
        assertDoesNotThrow(() -> library().cppFlags(WEB, "-Wall").plan());
    }

    @Test
    void isolatesDifferentFlagsAndMergesScopesInOrder() throws Exception {
        var sdk = library();
        sdk.ffm("local", f -> { f.cmake("-DBUILD_SHARED_LIBS=ON"); desktop(f); });
        sdk.jni("local", j -> { j.cmake("-DBUILD_SHARED_LIBS=ON");
            j.windows(t -> { t.architectures("x86_64"); t.cmake("-DPLATFORM=3"); });
            j.linux(t -> { t.architectures("x86_64"); t.cmake("-DPLATFORM=3"); });
            j.macos(t -> { t.architectures("x86_64", "aarch64"); t.cmake("-DPLATFORM=3"); });
            j.shared(t -> { t.cmake("-DPLATFORM=2"); t.cppFlags("-DINNER"); });
        });
        sdk.shared(b -> b.cppFlags("-DOUTER").cmake("-DPLATFORM=1"));
        var plan = sdk.plan();
        var jni = plan.requests().stream().filter(r -> r.backends().contains(JNI) && r.variant() == SHARED).findFirst().orElseThrow();
        var ffm = plan.requests().stream().filter(r -> r.backends().contains(FFM) && r.variant() == SHARED).findFirst().orElseThrow();
        assertEquals("jni_local_compile_shared", jni.producerTask());
        assertEquals("ffm_local_compile_shared", ffm.producerTask());
        assertNotEquals(jni.install(), ffm.install());
        assertThrows(IllegalArgumentException.class, () -> sdk.nativeBuild(SHARED));
        assertFalse(ffm.build().getBackends().contains(JNI));
        File output = plan.generateBindings();
        jni.build().generateCMake(sdk.getDirectory(), output, java.util.List.of(), jni.project());
        String cmake = Files.readString(jni.project().toPath().resolve("CMakeLists.txt"));
        assertEquals("3", jni.build().getCmakeDefinitions().get("PLATFORM"));
        assertEquals("1", ffm.build().getCmakeDefinitions().get("PLATFORM"));
        assertTrue(cmake.indexOf("-DOUTER") >= 0 && cmake.indexOf("-DINNER") > cmake.indexOf("-DOUTER"));
    }

    @Test
    void removesOnlyOwnedAdapterFilesAndGeneratesOnlyTheWasmLoader() throws Exception {
        var sdk = library().jni("local", j -> { j.cmake("-DBUILD_SHARED_LIBS=ON"); j.windows(o -> o.architectures("x86_64")); });
        var output = sdk.generate().toPath();
        assertTrue(Files.isDirectory(output.resolve("jni")));
        for (String folder : new String[]{"cpp", "ffm", "web"}) assertFalse(Files.exists(output.resolve(folder)));
        Path handwritten = sdk.adapterSource(JNI).toPath().resolve("User.java");
        Files.writeString(handwritten, "// user");
        library().web("local", w -> w.primaryArtifact()).generate();
        assertTrue(ModuleJavaSources.ownedFiles("counter", sdk.adapterSource(JNI)).isEmpty());
        assertTrue(Files.exists(handwritten));
        assertFalse(Files.exists(output.resolve("jni")));
        assertFalse(Files.exists(output.resolve("web/loaders/js")));
        assertTrue(Files.isDirectory(output.resolve("web/loaders/wasm")));
    }

    @Test
    void leavesLanguageCompatibilityToTheCompiler() throws Exception {
        var sdk = library().cmake("-DCMAKE_CXX_STANDARD=17").cpp("local", c -> { c.cmake("-DBUILD_SHARED_LIBS=OFF"); desktop(c); });
        Files.writeString(root.resolve("builder/src/main/cpp/counter.idl"), """
                interface Counter {
                    void Counter(long value);
                    [Operator="<=>"] long compare(long value);
                };
                """);
        var plan = sdk.plan();
        var output = plan.generateBindings();
        var request = plan.requests().get(0);
        request.build().generateCMake(sdk.getDirectory(), output, java.util.List.of(), request.project());
        assertTrue(Files.readString(request.project().toPath().resolve("CMakeLists.txt")).contains("CMAKE_CXX_STANDARD [=[17]=]"));
        sdk.shared(b -> b.cmake("-DCMAKE_CXX_STANDARD=20"));
        var cpp20 = sdk.plan().requests().get(0);
        cpp20.build().generateCMake(sdk.getDirectory(), output, java.util.List.of(), cpp20.project());
        assertTrue(Files.readString(cpp20.project().toPath().resolve("CMakeLists.txt")).contains("CMAKE_CXX_STANDARD [=[20]=]"));
    }

    @Test
    void prepareWebRequiresWasmEvenWhenJavaScriptGlueIsPresent() throws Exception {
        var plan = library().web("local", w -> w.primaryArtifact()).plan();
        plan.generateBindings();
        var adapter = plan.artifacts().adapter(LibraryBackend.WEB, List.of()).write(root.resolve("counter-web.jar").toFile());
        var game = Builder.game(List.of(adapter));
        var install = Files.createDirectories(root.resolve("install/lib"));
        var glue = Files.writeString(install.resolve("counter.js"), "glue");
        var jsOnly = new LibraryArchive(List.of(new ArchiveInput(glue.toFile()))).write(root.resolve("legacy.jar").toFile());
        var output = root.resolve("app");
        var error = assertThrows(UncheckedIOException.class, () -> game.prepareWeb(List.of(jsOnly), output.toFile()));
        assertTrue(error.getMessage().contains("counter.wasm"));

        byte[] module = {0, 97, 115, 109, 1, 0, 0, 0};
        Files.write(install.resolve("counter.wasm"), module);
        var runtime = plan.nativeArchive(plan.require(LibraryBackend.WEB, "local", "web", WEB), install.getParent().toFile())
                .write(root.resolve("counter-web-wasm-standalone.jar").toFile());
        game.prepareWeb(List.of(runtime), output.toFile());
        assertArrayEquals(module, Files.readAllBytes(output.resolve("counter.wasm")));
        assertEquals("glue", Files.readString(output.resolve("counter.js")));
        assertFalse(Files.readString(output.resolve("jparser.js")).contains("jpFormat"));
    }

    @Test
    void builderSelectsTheSharedLauncherOnlyForTheMainRuntime() throws Exception {
        var builder = library().web("release", w -> w.primaryArtifact())
                .web("shared", w -> w.linkerFlags("-sMAIN_MODULE=1"));
        var plan = builder.plan();
        var generated = plan.generateBindings();
        var main = plan.require(LibraryBackend.WEB, "shared", "web", WEB);
        var request = plan.request(main, null);
        request.build().generateCMake(builder.getDirectory(), generated, List.of(), request.project());
        Path cmake = request.project().toPath();
        assertTrue(Files.isRegularFile(cmake.resolve("web-heap.cpp")));
        assertTrue(Files.readString(cmake.resolve("web-pie.cmake")).contains("--pie"));
        assertTrue(Files.readString(cmake.resolve("web-pie.js")).contains("dylink.0"));
        String build = Files.readString(cmake.resolve("CMakeLists.txt"));
        assertTrue(build.contains("-sIMPORTED_MEMORY=1"));
        assertFalse(build.contains("GLOBAL_BASE"));

        var adapter = plan.artifacts().adapter(LibraryBackend.WEB, List.of()).write(root.resolve("counter.jar").toFile());
        try (var jar = new java.util.jar.JarFile(adapter)) {
            assertNotNull(jar.getEntry("META-INF/gdx-teavm.properties"));
            assertNotNull(jar.getEntry("META-INF/services/com.github.xpenatan.jparser.loader.web.WebLibrary"));
        }
        var game = Builder.game(List.of(adapter));
        var files = Files.createDirectories(root.resolve("runtime/lib"));
        Files.writeString(files.resolve("counter.js"), "factory");
        var wasm = files.resolve("counter.wasm");
        Files.write(wasm, new byte[] {0,97,115,109,1,0,0,0,0,15,8,'d','y','l','i','n','k','.','0',1,4,0,0,0,0});
        var shared = plan.nativeArchive(main, files.getParent().toFile()).write(root.resolve("shared.jar").toFile());
        var output = root.resolve("app");
        var startup = Files.writeString(root.resolve("start.js"), "launch();");
        game.prepareWeb(List.of(shared), output.toFile(), startup.toFile());
        assertTrue(Files.readString(output.resolve("start.js")).contains("globalThis.jpLoadWasmGC ="));
        assertFalse(Files.exists(output.resolve("jparser.js")));

        Files.write(wasm, new byte[] {0,97,115,109,1,0,0,0});
        var single = plan.require(LibraryBackend.WEB, "release", "web", WEB);
        var isolated = plan.nativeArchive(single, files.getParent().toFile()).write(root.resolve("isolated.jar").toFile());
        game.prepareWeb(List.of(isolated), output.toFile(), startup.toFile());
        assertFalse(Files.readString(output.resolve("start.js")).contains("globalThis.jpLoadWasmGC ="));
    }

    @Test
    void webRolesShareOneBindingAndRejectConflictingRuntimes() throws Exception {
        var plan = library().web("release", w -> w.primaryArtifact())
                .web("shared", w -> w.linkerFlags("-sSIDE_MODULE=2")).plan();
        plan.generateBindings();
        var payloads = plan.payloads(LibraryBackend.WEB);
        assertEquals(List.of("wasm-standalone", "wasm-shared"), payloads.stream().map(LibraryPlan.Payload::classifier).toList());
        assertEquals(2, payloads.get(0).archive().getInputs().size());
        assertEquals(1, payloads.get(1).archive().getInputs().size());
        var adapter = plan.artifacts().adapter(LibraryBackend.WEB, List.of()).write(root.resolve("counter.jar").toFile());
        var game = Builder.game(List.of(adapter));
        var output = root.resolve("app").toFile();
        var files = Files.createDirectories(root.resolve("runtime/lib"));
        Files.writeString(files.resolve("counter.js"), "factory");
        var wasm = files.resolve("counter.wasm");
        byte[] standalone = {0, 97, 115, 109, 1, 0, 0, 0};
        byte[] side = {0, 97, 115, 109, 1, 0, 0, 0, 0, 15, 8, 'd','y','l','i','n','k','.','0', 1,4,0,0,0,0};
        var single = plan.require(LibraryBackend.WEB, "release", "web", WEB);
        var shared = plan.require(LibraryBackend.WEB, "shared", "web", WEB);
        var sdk = plan.artifacts().nativePackage(LibraryBackend.WEB, WEB, plan.request(shared, null).install());
        assertEquals("counter-web:wasm-shared", sdk.getManifestAttributes().get("JParser-Classifier"));
        assertEquals(1, sdk.getInputs().size());
        assertThrows(IllegalArgumentException.class, () -> plan.artifacts().nativePackage(LibraryBackend.WEB, WEB, root.toFile()));
        Files.write(wasm, standalone);
        var isolated = plan.nativeArchive(single, files.getParent().toFile()).write(root.resolve("isolated.jar").toFile());
        var bad = plan.nativeArchive(shared, files.getParent().toFile()).write(root.resolve("bad.jar").toFile());
        assertTrue(assertThrows(UncheckedIOException.class, () -> game.prepareWeb(List.of(bad), output))
                .getMessage().contains("dylink.0"));
        Files.write(wasm, side);
        var linked = plan.nativeArchive(shared, files.getParent().toFile()).write(root.resolve("linked.jar").toFile());
        assertTrue(assertThrows(UncheckedIOException.class, () -> game.prepareWeb(List.of(linked), output))
                .getMessage().contains("Missing Wasm host"));
        assertTrue(assertThrows(UncheckedIOException.class, () -> game.prepareWeb(List.of(isolated, linked), output))
                .getMessage().contains("Multiple Wasm providers"));
        Files.write(wasm, java.util.Arrays.copyOf(side, side.length - 1));
        var broken = plan.nativeArchive(shared, files.getParent().toFile()).write(root.resolve("broken.jar").toFile());
        assertTrue(assertThrows(UncheckedIOException.class, () -> game.prepareWeb(List.of(broken), output))
                .getMessage().contains("Truncated"));

        byte[] duplicate = java.util.Arrays.copyOf(side, side.length * 2 - 8);
        System.arraycopy(side, 8, duplicate, side.length, side.length - 8);
        Files.write(wasm, duplicate);
        var repeated = plan.nativeArchive(shared, files.getParent().toFile()).write(root.resolve("repeat.jar").toFile());
        assertTrue(assertThrows(UncheckedIOException.class, () -> game.prepareWeb(List.of(repeated), output))
                .getMessage().contains("misplaced"));

        side[20] = 5;
        Files.write(wasm, side);
        var invalid = plan.nativeArchive(shared, files.getParent().toFile()).write(root.resolve("invalid.jar").toFile());
        assertTrue(assertThrows(UncheckedIOException.class, () -> game.prepareWeb(List.of(invalid), output))
                .getMessage().contains("Truncated"));
    }

    @Test
    void removesClassifiersOnlyWhenMarkedForThisLibraryAndVersion() throws Exception {
        var plan = library().web("local", w -> w.primaryArtifact()).plan();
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
