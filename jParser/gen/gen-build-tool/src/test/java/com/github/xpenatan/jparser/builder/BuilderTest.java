package com.github.xpenatan.jparser.builder;

import static org.junit.jupiter.api.Assertions.*;
import com.github.xpenatan.jparser.builder.tool.LibraryBackend;
import com.github.xpenatan.jparser.model.LibraryReader;
import com.github.xpenatan.jparser.model.RecipeIO;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.ArrayList;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BuilderTest {
    @TempDir Path directory;

    @Test
    void infersMultipleObjectArraysWithoutPerLibraryMappings() throws Exception {
        var builder = counter();
        Path idl = directory.resolve("src/main/cpp/counter.idl");
        String library = """
                interface Lists {
                    static void submit([Ref] NativeObjects_Item items);
                    static void compare([Ref] NativeObjects_Item left, [Ref] NativeObjects_Other right);
                };

                interface Other {
                    void Other();
                };

                interface Item {
                    void Item();
                };
                """;
        Files.writeString(idl, library);
        Path output = builder.generate().toPath();
        String merged = Files.readString(output.resolve("webidl/library.idl"));
        assertEquals(1, merged.lines().filter("interface NativeObjects_Item {"::equals).count());
        assertTrue(merged.contains("Other at(unsigned long index)"));
        assertTrue(Files.readString(output.resolve("webidl/check.cpp"))
                .contains("using NativeObjects_Other = jparser::NativeObjects<Other>;"));
        var method = LibraryReader.read(directory, builder.definition()).forOwner("Lists").get(1);
        assertEquals("demo.counter.Item[]", method.parameters().get(0).javaType());
        assertEquals("demo.counter.Other[]", method.parameters().get(1).javaType());
        Files.writeString(idl, library.replace("NativeObjects_Other", "NativeObjects_Unknown"));
        var error = assertThrows(IllegalArgumentException.class, builder::generate);
        assertTrue(error.getMessage().contains("counter.idl:3:") && error.getMessage().contains("Unknown"));
    }

    @Test
    void rejectsCreatingAndRebuildingACombinedWebProject() throws Exception {
        var game = Builder.game(List.of());
        Path project = directory.resolve("project");
        var generate = assertThrows(IllegalArgumentException.class, () ->
                game.generateCombinedCMake("bundle", LibraryBackend.WEB, List.of(), List.of(), project.toFile(),
                        new com.github.xpenatan.jparser.builder.game.GameBuilder.CombinedOptions(null, java.util.Map.of(), "", "", false)));
        assertTrue(generate.getMessage().contains("JNI or FFM"));
        assertFalse(Files.exists(project));

        Files.createDirectories(project);
        Files.writeString(project.resolve("combined.properties"), "backend=WEB\nconfiguration=Release\n");
        File jar = directory.resolve("runtime.jar").toFile();
        var rebuild = assertThrows(IllegalArgumentException.class, () ->
                game.buildCombinedNatives(project.toFile(), directory.resolve("work").toFile(), jar));
        assertTrue(rebuild.getMessage().contains("JNI or FFM"));
        assertFalse(jar.exists());
    }

    private static Builder bindings(Builder builder) {
        return builder.jni("local", j -> { j.cmake("-DBUILD_SHARED_LIBS=ON"); j.windows(o -> o.architectures("x86_64")); }).ffm("local", f -> { f.cmake("-DBUILD_SHARED_LIBS=ON"); f.linux(o -> o.architectures("x86_64")); })
                .cpp("local", c -> c.web(o -> o.cmake("-DBUILD_SHARED_LIBS=OFF"))).web("local", w -> {});
    }

    @Test
    void renamesIdlMethodsWithoutChangingNativeNames() throws Exception {
        var builder = counter();
        Files.writeString(directory.resolve("src/main/cpp/counter.idl"), """
                enum Mode {
                    "MODE_ONE", //[-RENAME=One]
                    "MODE_TWO"  //[-RENAME=Two]
                };

                interface Event {
                };

                [JSImplementation="Event"]
                interface EventImpl {
                    void OnValue(long value);
                };

                interface Counter {
                    void Counter();
                    void SetListener(Event callback);
                    [BindTo="SetUsage"] void SetUsage__0(Mode mode);
                    [BindTo="SetUsage"] void SetUsage__1(Mode mode, long count);
                    long Read(); //[-RENAME=GetValue]
                    static long Version();
                };
                """);
        var seen = new ArrayList<String>();
        builder.idlRenaming(name -> {
            seen.add(name);
            return Character.toLowerCase(name.charAt(0)) + name.substring(1);
        });
        Path output = builder.generate().toPath();
        assertFalse(seen.contains("Counter"));
        assertTrue(seen.containsAll(List.of("SetUsage", "GetValue", "Version", "OnValue")));
        var recipe = RecipeIO.read(output.resolve("recipe/binding.json"));
        assertEquals(List.of("One", "Two"), recipe.enumTypes().get(0).enumNames());
        assertEquals(2, recipe.forOwner("Counter").stream().filter(o -> o.name().equals("setUsage")).count());
        String cpp = Files.readString(output.resolve("abi/src/counter.cpp"));
        assertTrue(cpp.contains("->SetUsage(") && cpp.contains("->Read()") && cpp.contains("Counter::Version()"));
        String java = Files.readString(directory.resolve("core/src/main/java/demo/counter/Counter.java"));
        assertTrue(java.contains("void setUsage(") && java.contains("int getValue()"));
        String callback = Files.readString(directory.resolve("core/src/main/java/demo/counter/EventImpl.java"));
        assertTrue(callback.contains("void onValue(int value)") && cpp.contains("void OnValue("));
        builder.idlRenaming(name -> "class");
        assertThrows(IllegalArgumentException.class, builder::definition);
    }

    private Builder counter() throws Exception {
        return bindings(counterSources());
    }

    private Builder counterSources() throws Exception {
        Path source = Files.createDirectories(directory.resolve("src/main/cpp"));
        Files.writeString(source.resolve("counter.idl"), """
                interface Counter {
                    void Counter(long initial);
                    long value();
                };
                """);
        var builder = Builder.library(directory.toFile(), "counter", "demo.counter", "counter/Counter.hpp").abiMajor(1)
                .coreSource(directory.resolve("core/src/main/java").toFile());
        for (var backend : LibraryBackend.values()) {
            builder.adapterSource(backend, directory.resolve(backend.getModule()).resolve("src/main/java").toFile());
        }
        return builder;
    }

    @Test
    void discoversGroupedAndExistingFlatBackendModules() throws Exception {
        File builder = Files.createDirectory(directory.resolve("builder")).toFile();
        Path web = directory.resolve("bindings/web/src/main/java");
        assertEquals(web.toFile(), LibraryBackend.sourceDirectories(builder).get(LibraryBackend.WEB));

        Files.createDirectories(directory.resolve("platform/desktop/ffm"));
        assertEquals(directory.resolve("bindings/ffm/src/main/java").toFile(),
                LibraryBackend.sourceDirectories(builder).get(LibraryBackend.FFM));
        Files.createDirectories(directory.resolve("shared/jni"));
        Path flatFfm = Files.createDirectories(directory.resolve("desktop/ffm"));
        Path groupedJni = Files.createDirectories(directory.resolve("platform/shared/jni"));
        var sources = LibraryBackend.sourceDirectories(builder);
        assertEquals(groupedJni.resolve("src/main/java").toFile(), sources.get(LibraryBackend.JNI));
        assertEquals(directory.resolve("platform/desktop/ffm/src/main/java").toFile(), sources.get(LibraryBackend.FFM));
        Files.delete(directory.resolve("platform/desktop/ffm"));
        Files.createDirectories(directory.resolve("bindings/cpp"));
        assertEquals(flatFfm.resolve("src/main/java").toFile(), LibraryBackend.sourceDirectories(builder).get(LibraryBackend.FFM));
    }

    @Test
    void prefersWebAndStillDiscoversExistingTeaVmModules() throws Exception {
        Files.createDirectories(directory.resolve("bindings/teavm"));
        File root = directory.resolve("builder").toFile();
        var legacy = Builder.library(root, "counter", "demo.counter", "Counter.hpp").abiMajor(1);
        assertEquals(directory.resolve("bindings/teavm/src/main/java").toFile(), legacy.adapterSource(LibraryBackend.WEB));
        assertEquals(directory.resolve("bindings/teavm/build/emscripten/web_wasm").toFile(), legacy.nativeInstallDirectory(NativeVariant.WEB));
        Files.createDirectories(directory.resolve("bindings/web"));
        assertEquals(directory.resolve("bindings/web/src/main/java").toFile(), LibraryBackend.sourceDirectories(root).get(LibraryBackend.WEB));
    }

    @Test
    void usesSnakeCaseNativeInstallDirectoriesAndNamesNativeClassifiers() {
        var library = Builder.library(directory.resolve("builder").toFile(), "counter", "demo.counter", "Counter.hpp").abiMajor(1);
        Path installs = directory.resolve("builder/build/jParser");
        assertEquals(installs.resolve("static").toFile(), library.nativeInstallDirectory(NativeVariant.STATIC));
        assertEquals(installs.resolve("shared").toFile(), library.nativeInstallDirectory(NativeVariant.SHARED));
        assertEquals(installs.resolve("web_static").toFile(), library.nativeInstallDirectory(NativeVariant.WEB_STATIC));
        assertEquals(directory.resolve("bindings/web/build/emscripten/web_wasm").toFile(), library.nativeInstallDirectory(NativeVariant.WEB));
        library.bindingsDirectory(new File("../adapters"));
        assertEquals(directory.resolve("adapters/web/build/emscripten/web_wasm").toFile(), library.nativeInstallDirectory(NativeVariant.WEB));
        library.emscriptenDirectory(new File("build/browser"));
        assertEquals(directory.resolve("builder/build/browser/web_wasm").toFile(), library.nativeInstallDirectory(NativeVariant.WEB));
        assertEquals("linux-arm64", LibraryBackend.JNI.nativeClassifier(NativeVariant.SHARED, "linux-arm64"));
        assertEquals("windows-x86_64", LibraryBackend.FFM.nativeClassifier(NativeVariant.SHARED, "windows-x86_64"));
        assertEquals("linux-arm64-static", LibraryBackend.CPP.nativeClassifier(NativeVariant.STATIC, "linux-arm64"));
        assertThrows(IllegalArgumentException.class, () -> LibraryBackend.WEB.nativeClassifier(NativeVariant.STATIC, "linux-arm64"));
    }

    @Test
    void packagesOnlyTheSelectedSharedBinaryAndTheCompleteStaticInstall() throws Exception {
        var artifacts = Builder.library(directory.toFile(), "counter", "demo.counter", "Counter.hpp").abiMajor(1).artifacts();
        Files.createDirectories(directory.resolve("bin"));
        Files.createDirectories(directory.resolve("lib"));
        Files.writeString(directory.resolve("sdk.properties"), "unused");
        for (var platform : List.of("windows-x86_64", "macos-aarch64", "linux-x86_64", "android-arm64-v8a", "android-x86_64")) {
            boolean windows = platform.startsWith("windows-");
            String file = windows ? "counter.dll" : platform.startsWith("macos-") ? "libcounter.dylib" : "libcounter.so";
            byte[] bytes = platform.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            Files.write(directory.resolve(windows ? "bin" : "lib").resolve(file), bytes);
            var backends = platform.startsWith("android-") ? List.of(LibraryBackend.JNI, LibraryBackend.CPP)
                    : List.of(LibraryBackend.JNI, LibraryBackend.FFM, LibraryBackend.CPP);
            for (var backend : backends) {
                var jar = artifacts.nativePackage(backend, NativeVariant.SHARED, directory.toFile(), platform)
                        .write(directory.resolve("classifier.jar").toFile());
                try (var archive = new java.util.jar.JarFile(jar)) {
                    String entry = platform.startsWith("android-") ? "lib/" + platform.substring("android-".length()) + "/" + file : file;
                    assertEquals(List.of(entry), archive.stream().filter(e -> !e.isDirectory())
                            .map(e -> e.getName()).filter(name -> !name.equals(java.util.jar.JarFile.MANIFEST_NAME)).toList());
                    try (var input = archive.getInputStream(archive.getJarEntry(entry))) {
                        assertArrayEquals(bytes, input.readAllBytes());
                    }
                }
            }
        }
        var install = Files.createDirectory(directory.resolve("ios-static"));
        var inputs = List.of("lib/libcounter.a", "implementation/libengine.a", "include/counter/Counter.hpp",
                "include/counter/abi.h", "sdk.properties", "link-options.txt");
        for (String path : inputs) {
            Files.createDirectories(install.resolve(path).getParent());
            Files.writeString(install.resolve(path), path);
        }
        var ios = artifacts.nativePackage(LibraryBackend.CPP, NativeVariant.STATIC, install.toFile(), "ios-arm64")
                .write(directory.resolve("ios.jar").toFile());
        try (var archive = new java.util.jar.JarFile(ios)) {
            assertEquals(inputs.stream().sorted().toList(), archive.stream().filter(e -> !e.isDirectory()).map(e -> e.getName())
                    .filter(name -> !name.equals(java.util.jar.JarFile.MANIFEST_NAME)).sorted().toList());
        }
    }

    @Test
    void generatesInDefaultOrCustomLayoutWithPerBackendOverrides() throws Exception {
        Path builderDir = Files.createDirectory(directory.resolve("builder"));
        Path idl = Files.createDirectories(builderDir.resolve("src/main/cpp")).resolve("counter.idl");
        Files.writeString(idl, """
                interface Counter {
                    static long value();
                };
                """);
        var library = Builder.library(builderDir.toFile(), "counter", "demo.counter", "Counter.hpp").abiMajor(1);
        bindings(library).generate();
        Path counter = Path.of("src/main/java/demo/counter/Counters.java");
        for (String module : List.of("core", "bindings/jni", "bindings/ffm", "bindings/web", "bindings/cpp")) {
            assertTrue(Files.isRegularFile(directory.resolve(module).resolve(counter)), module);
        }

        library.coreSource(new File("../api/src/main/java"))
                .adapterSource(LibraryBackend.WEB, new File("../browser/src/main/java"))
                .platformDirectory(new File("../ports"))
                .generate();
        for (String module : List.of("api", "ports/shared/jni", "ports/desktop/ffm", "browser")) {
            assertTrue(Files.isRegularFile(directory.resolve(module).resolve(counter)), module);
        }
        assertFalse(Files.exists(directory.resolve("ports/web")));
        library.bindingsDirectory(new File("../adapters")).generate();
        for (String module : List.of("adapters/jni", "adapters/ffm", "adapters/cpp", "browser")) {
            assertTrue(Files.isRegularFile(directory.resolve(module).resolve(counter)), module);
        }
        Files.writeString(directory.resolve("browser/src/main/java/demo/counter/BrowserOnly.java"),
                "package demo.counter; class BrowserOnly {}");
        File archive = directory.resolve("browser-sources.jar").toFile();
        library.artifacts().sources(LibraryBackend.WEB).write(archive);
        try (var jar = new java.util.jar.JarFile(archive)) {
            assertNotNull(jar.getEntry("java/demo/counter/Counters.java"));
            assertNotNull(jar.getEntry("java/demo/counter/BrowserOnly.java"));
        }
    }

    @Test
    void resolvesDeclaredTransferTypesBeforeUseAndPreservesExplicitMappings() throws Exception {
        var builder = counter().javaType("EngineText", "DOMString");
        Path idl = directory.resolve("src/main/cpp/counter.idl");
        String source = """
                interface Counter {
                    [Value] static EngineText echo([Ref] NativeText input);
                    static void submit([Ref] NativeObjects objects);
                };

                interface NativeText {
                };

                interface EngineText {
                };

                interface NativeObjects {
                    Item at(unsigned long index);
                };

                interface Item {
                    void Item();
                };
                """;
        Files.writeString(idl, source);
        var implicit = LibraryReader.read(directory, builder.definition());
        var echo = implicit.forOwner("Counter").stream().filter(op -> op.name().equals("echo")).findFirst().orElseThrow();
        assertEquals("String", echo.javaResult());
        assertEquals("String", echo.parameters().get(0).javaType());
        var submit = implicit.forOwner("Counter").stream().filter(op -> op.name().equals("submit")).findFirst().orElseThrow();
        assertEquals("demo.counter.Item[]", submit.parameters().get(0).javaType());

        Files.writeString(idl, source.replace("interface NativeText", "/* @jparser JavaType=\"DOMString\" */\ninterface NativeText")
                .replace("interface NativeObjects", "/* @jparser JavaType=\"Item[]\" */\ninterface NativeObjects"));
        assertEquals(implicit.abiFingerprint(), LibraryReader.read(directory, builder.definition()).abiFingerprint());

        builder.javaType("NativeText", "ByteBuffer");
        var annotated = LibraryReader.read(directory, builder.definition());
        assertEquals(implicit.abiFingerprint(), annotated.abiFingerprint());
        Files.writeString(idl, source);
        var overridden = LibraryReader.read(directory, builder.definition());
        var changed = overridden.forOwner("Counter").stream().filter(op -> op.name().equals("echo")).findFirst().orElseThrow();
        assertEquals("java.nio.ByteBuffer", changed.parameters().get(0).javaType());
    }

    @Test
    void suppliesOnlyUsedSdkTransfersAndSpecializesTheObjectArray() throws Exception {
        var builder = counter();
        Path idl = directory.resolve("src/main/cpp/counter.idl");
        String library = """
                interface Item {
                    void Item();
                };

                interface Counter {
                    [Value] static NativeText echo([Ref] NativeText text);
                    static void submit([Ref] NativeObjects items);
                };
                """;
        Files.writeString(idl, library);
        var missing = assertThrows(IllegalArgumentException.class, () -> LibraryReader.read(directory, builder.definition()));
        assertTrue(missing.getMessage().contains("NativeObjects"));
        builder.javaType("NativeObjects", "Item[]");
        Path output = builder.generate().toPath();
        Path merged = output.resolve("webidl/library.idl");
        String generated = Files.readString(merged);
        assertTrue(generated.startsWith(library));
        assertEquals(1, generated.lines().filter("interface NativeText {"::equals).count());
        assertTrue(generated.contains("Item at(unsigned long index)"));
        assertFalse(generated.contains("interface NativeWide"));
        assertTrue(Files.readString(output.resolve("webidl/check.cpp")).contains("jparser::NativeObjects<Item>"));
        assertTrue(Files.isRegularFile(output.resolve("abi/include/jparser/NativeTypes.hpp")));

        String local = library + """

                interface NativeText {
                    unsigned long size();
                    void appendInts([Ref] NativeInts values);
                };
                """;
        Files.writeString(idl, local);
        builder.generate();
        assertEquals(1, Files.readString(merged).lines().filter("interface NativeText {"::equals).count());
        assertTrue(Files.readString(merged).contains("interface NativeInts {"));
        assertFalse(Files.readString(output.resolve("webidl/check.cpp")).contains("using jparser::NativeText;"));
        assertEquals(local, Files.readString(idl));
    }

    @Test
    void generatesCMakeWithOnlyTheChosenVariantsOptionsWithoutCompiling() throws Exception {
        var builder = counterSources().cppFlags(NativeVariant.STATIC, "-DCOUNTER_CHECKS=0")
                .cppFlags(NativeVariant.WEB, "-DCOUNTER_CHECKS=1")
                .cFlags("-DC_ONLY=1").cppFlags("-DCPP_ONLY=1").linkerFlags(NativeVariant.WEB, "-sASSERTIONS=1");
        Path web = builder.generateCMake(NativeVariant.WEB).toPath();
        String webProject = Files.readString(web.resolve("CMakeLists.txt"));
        assertTrue(webProject.contains("COUNTER_CHECKS=1"));
        assertFalse(webProject.contains("COUNTER_CHECKS=0"));
        assertTrue(webProject.contains("-sASSERTIONS=1"));
        Path host = builder.generateCMake(NativeVariant.STATIC).toPath();
        String hostProject = Files.readString(host.resolve("CMakeLists.txt"));
        assertTrue(hostProject.contains("COUNTER_CHECKS=0"));
        assertFalse(hostProject.contains("-sASSERTIONS=1"));
        assertTrue(hostProject.contains("list(APPEND jp_c_flags [=[-DC_ONLY=1]=]"));
        assertTrue(hostProject.contains("list(APPEND jp_cxx_flags [=[-DCPP_ONLY=1]=]"));
        assertTrue(Files.isRegularFile(host.resolve("CMakePresets.json")));
        assertFalse(Files.exists(directory.resolve("build/jParser")));
        assertFalse(Files.exists(directory.resolve("build/tmp")));
        assertFalse(Files.exists(host.resolveSibling("static_objects")));
    }

    @Test
    void selectsOsArchitectureAndBuildStyleIndependently() {
        var builds = new NativeBuilds();
        builds.platform("windows", opts -> opts.cppFlags("/W3"));
        builds.platform("linux", opts -> opts.cppFlags("-Wextra"));
        builds.variant(NativeVariant.STATIC, opts -> opts.cFlags("-DDEBUG_BUILD"));
        builds.platform("macos-aarch64", NativeVariant.STATIC, opts -> opts.cppFlags("-mcpu=apple-m1"));
        assertEquals(List.of("/W3"), selectedFlags(builds, "windows-x86_64", NativeVariant.SHARED));
        assertEquals(List.of("-Wextra", "-DDEBUG_BUILD"), selectedFlags(builds, "linux-aarch64", NativeVariant.STATIC));
        assertEquals(List.of("-DDEBUG_BUILD", "-mcpu=apple-m1"), selectedFlags(builds, "macos-aarch64", NativeVariant.STATIC));
        assertEquals(List.of("-DDEBUG_BUILD"), selectedFlags(builds, "macos-x86_64", NativeVariant.STATIC));
        assertTrue(selectedFlags(builds, "macos-aarch64", NativeVariant.SHARED).isEmpty());
        assertTrue(selectedFlags(builds, "web", NativeVariant.WEB).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> builds.platform("windows", NativeVariant.WEB, opts -> {}));
    }

    private static List<String> selectedFlags(NativeBuilds builds, String platform, NativeVariant variant) {
        return builds.resolve(platform, variant).flags.stream().map(NativeFlag::value).toList();
    }

    @Test
    void scopedSourcesAndFlagsReachOnlyMatchingCMakeProjects() throws Exception {
        Files.createDirectory(directory.resolve("browser-sources"));
        var builder = counterSources().cppFlags(NativeVariant.WEB, "-DLEGACY_WEB").nativeBuild(builds -> {
            builds.common(opts -> opts.cmake("-DMODE=0"));
            builds.platform("web", opts -> {
                opts.cmake("-DMODE=1");
                opts.addCppSource(new File("browser-sources"));
                opts.cppInclude("browser/**");
                opts.cppExclude("benchmark/**");
            });
            builds.variant(NativeVariant.WEB, opts -> opts.linkerFlags("-sASSERTIONS=1"));
            builds.platform("web", NativeVariant.WEB_STATIC, opts -> opts.cppFlags("-DARCHIVE_BUILD"));
        });
        for (NativeVariant variant : NativeVariant.values()) {
            Path cmake = builder.generateCMake(variant).toPath();
            String project = Files.readString(cmake.resolve("CMakeLists.txt"));
            assertEquals(variant.isWeb(), project.contains("set(MODE [=[1]=]"), variant.name());
            assertEquals(!variant.isWeb(), project.contains("set(MODE [=[0]=]"), variant.name());
            assertEquals(variant == NativeVariant.WEB, project.contains("-DLEGACY_WEB"), variant.name());
            assertEquals(variant == NativeVariant.WEB, project.contains("-sASSERTIONS=1"), variant.name());
            assertEquals(variant == NativeVariant.WEB_STATIC, project.contains("-DARCHIVE_BUILD"), variant.name());
            Path selection = cmake.resolve("source-selection.cmake");
            assertEquals(variant.isWeb(), Files.exists(selection), variant.name());
            if (variant.isWeb()) {
                String sources = Files.readString(selection);
                assertTrue(sources.contains("browser-sources"));
                assertTrue(sources.contains("^browser/"));
                assertTrue(sources.contains("^benchmark/"));
            }
        }
    }

    @Test
    void replacesLegacyHeadingWithOriginalBannerAndNoFooter() throws Exception {
        var builder = counter();
        var root = directory.resolve("core/src/main/java");
        var file = Files.createDirectories(root.resolve("demo/counter")).resolve("Counter.java");
        Files.writeString(file, "// Generated by jParser for counter.\r\npackage demo.counter;\r\n");
        assertTrue(ModuleJavaSources.ownedFiles("other", root.toFile()).isEmpty());
        builder.generate();
        String source = Files.readString(file);
        assertTrue(source.startsWith("""
                /*-------------------------------------------------------
                 * This file was generated by JParser
                 *
                 * Do not make changes to this file
                 *-------------------------------------------------------*/

                package demo.counter;
                """));
        assertTrue(source.stripTrailing().endsWith("}"));
        Files.writeString(file, source.replace("\n", "\r\n"));
        assertTrue(ModuleJavaSources.ownedFiles("counter", root.toFile()).contains(file.toFile()));
        builder.generate();
        assertEquals(source, Files.readString(file));
    }

    @Test
    void coreSourcesSurviveCleanAndRegenerateAlongsideHandwrittenClasses() throws Exception {
        Builder builder = counter();
        Path output = builder.generate().toPath();
        Path core = directory.resolve("core/src/main/java/demo/counter");
        Path handle = core.resolve("Counter.java");
        Path handwritten = core.resolve("GameHelper.java");
        Files.writeString(handwritten, "package demo.counter; class GameHelper {}");
        assertTrue(Files.isRegularFile(handle));
        assertFalse(Files.exists(output.resolve("api/java")));
        // The builder output can be lost between generations, including its list of generated sources.
        Files.delete(output.resolve("api/core-sources.sha256"));
        Files.writeString(directory.resolve("src/main/cpp/counter.idl"), """
                interface Other {
                    static long count();
                };
                """);
        builder.generate();
        assertFalse(Files.exists(handle));
        assertEquals("package demo.counter; class GameHelper {}", Files.readString(handwritten));
        Files.writeString(core.resolve("Counters.java"), "package demo.counter; class Counters {}");
        assertThrows(IllegalArgumentException.class, builder::generate);
        assertEquals("package demo.counter; class Counters {}", Files.readString(core.resolve("Counters.java")));
    }

    @Test
    void platformOwnsPublicClassesAndCanObfuscateNativeNames() throws Exception {
        Builder builder = counter();
        builder.generate();
        var readable = LibraryReader.read(directory, builder.definition());
        Path module = builder.adapterSource(LibraryBackend.JNI).toPath();
        Path folder = module.resolve("demo/counter");
        Path holder = folder.resolve("natives/CounterNatives.java");
        assertTrue(Files.isRegularFile(holder));
        String implementation = Files.readString(folder.resolve("Counter.java"));
        assertTrue(implementation.contains("CounterNatives.nCounterValue(self)"));
        Path stubFile = directory.resolve("core/src/main/java/demo/counter/Counter.java");
        String stub = Files.readString(stubFile);
        assertTrue(stub.contains("Compile-only jParser API"));
        assertFalse(stub.contains("CounterNatives"));
        assertFalse(Files.exists(folder.resolve("CounterOps.java")));
        assertFalse(Files.exists(folder.resolve("loader/CounterLoader.java")));

        builder.obfuscateBindings(true);
        Path output = builder.generate().toPath();
        var encoded = RecipeIO.read(output.resolve("recipe/binding.json"));
        var value = encoded.forOwner("Counter").stream().filter(op -> op.name().equals("value")).findFirst().orElseThrow();
        Path encodedHolder = module.resolve(encoded.bindingType().replace('.', '/') + ".java");
        assertFalse(Files.exists(holder));
        Path resources = output.resolve("api/resources/META-INF");
        assertTrue(Files.readString(resources.resolve("jparser/libraries/counter.properties")).contains("facade=demo.counter.Counters\n"));
        assertTrue(Files.readString(resources.resolve("proguard/jparser-counter.pro")).contains("demo.counter.Counters"));
        assertTrue(Files.readString(encodedHolder).contains("native int " + value.hook() + "("));
        assertFalse(value.symbol().contains("value"));
        assertEquals(readable.apiFingerprint(), encoded.apiFingerprint());
        assertNotEquals(readable.abiFingerprint(), encoded.abiFingerprint());
        assertEquals(encoded, LibraryReader.read(directory, builder.definition()));
        assertEquals(stub, Files.readString(stubFile));
    }

    @Test
    void adapterGenerationPreservesHandwrittenFilesAndRepairsMissingSources() throws Exception {
        Builder builder = counter();
        Path jni = builder.adapterSource(LibraryBackend.JNI).toPath().resolve("demo/counter/CounterJni.java");
        Path web = builder.adapterSource(LibraryBackend.WEB).toPath().resolve("demo/counter/CounterWeb.java");
        Files.createDirectories(web.getParent());
        Files.writeString(web, "package demo.counter; class CounterWeb {}");
        assertThrows(IllegalArgumentException.class, builder::generate);
        assertFalse(Files.exists(jni));
        assertEquals("package demo.counter; class CounterWeb {}", Files.readString(web));

        Path helper = web.resolveSibling("BrowserHelper.java");
        Files.move(web, helper);
        Files.writeString(helper, "package demo.counter; class BrowserHelper {}");
        Path output = builder.generate().toPath();
        assertFalse(Files.exists(output.resolve("jni/java")));
        byte[] expected = Files.readAllBytes(jni);
        Files.delete(jni);
        builder.generate();
        assertArrayEquals(expected, Files.readAllBytes(jni));
        assertEquals("package demo.counter; class BrowserHelper {}", Files.readString(helper));

        var archives = new ArrayList<File>();
        for (var backend : LibraryBackend.values()) {
            var archive = directory.resolve("counter-" + backend.getDirectory() + "-sources.jar").toFile();
            archives.add(builder.artifacts().sources(backend).write(archive));
        }
        LibraryBindings.verify(output.toFile(), archives);
    }

    @Test
    void gameUsesPublishedCppBindingsAndAcceptsOlderRecipes() throws Exception {
        Builder library = counter();
        File generated = library.generate();
        var artifacts = library.artifacts();
        File classes = artifacts.compileApi(directory.resolve("api-classes").toFile());
        File api = artifacts.api(List.of(classes)).write(directory.resolve("api.jar").toFile());
        var game = Builder.game(List.of(api));
        var source = Path.of("demo/counter/CounterJNative.java");
        var published = library.adapterSource(LibraryBackend.CPP).toPath().resolve(source);
        Path output = directory.resolve("game");
        File recipe = artifacts.recipe().write(directory.resolve("recipe.jar").toFile());
        game.generateBindings(List.of(recipe), output.toFile());
        assertEquals(-1L, Files.mismatch(published, output.resolve("java").resolve(source)));

        File metadata = new File(generated, "recipe/binding.json");
        File oldRecipe = new LibraryArchive(List.of(new ArchiveInput(metadata, LibraryArtifacts.RECIPES, "counter.json")))
                .write(directory.resolve("old-recipe.jar").toFile());
        game.generateBindings(List.of(oldRecipe), output.toFile());
        assertTrue(Files.isRegularFile(output.resolve("java").resolve(source)));
        assertTrue(Files.isRegularFile(output.resolve("native/jp_demo_counter_counter.h")));
        assertTrue(Files.isRegularFile(output.resolve("java/com/github/xpenatan/jparser/loader/JParserLibraryLoader.java")));
    }

    @Test
    void failedGenerationKeepsPreviousOutputsAndRetryRemovesStaleFiles() throws Exception {
        Builder library = counter();
        Path output = library.generate().toPath();
        Path recipe = output.resolve("recipe/binding.json");
        byte[] original = Files.readAllBytes(recipe);
        Path stale = Files.createFile(output.resolve("obsolete.java"));
        Path idl = directory.resolve("src/main/cpp/counter.idl");
        String valid = Files.readString(idl);
        Files.writeString(idl, "");
        assertThrows(IllegalArgumentException.class, library::generate);
        assertArrayEquals(original, Files.readAllBytes(recipe));
        assertTrue(Files.exists(stale));

        Files.writeString(idl, valid);
        library.generate();
        assertFalse(Files.exists(stale));
        assertThrows(IllegalArgumentException.class, () -> library.generate(directory.toFile()));
        assertEquals(valid, Files.readString(idl));
    }

    @Test
    void concurrentVariantsCanRequestTheSameGeneratedLibrary() throws Exception {
        Builder library = counter();
        var pool = Executors.newFixedThreadPool(2);
        try {
            Callable<File> generate = library::generate;
            var futures = pool.invokeAll(List.of(generate, generate));
            assertEquals(futures.get(0).get(), futures.get(1).get());
            Path recipe = futures.get(0).get().toPath().resolve("recipe/binding.json");
            Files.setLastModifiedTime(recipe, FileTime.fromMillis(123456000L));
            FileTime modified = Files.getLastModifiedTime(recipe);
            library.generate();
            assertEquals(modified, Files.getLastModifiedTime(recipe));
        } finally {
            pool.shutdownNow();
        }
    }
}
