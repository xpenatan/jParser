package com.github.xpenatan.jparser.builder;

import com.github.xpenatan.jparser.builder.tool.LibraryBackend;
import com.github.xpenatan.jparser.model.RecipeIO;
import java.io.ByteArrayOutputStream;
import java.io.ObjectOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FfmGenerationTest {
    @TempDir Path root;
    private static final String IDL = """
            interface Counter {
                void Counter(long initial);
                attribute long number;
                long read();
                long read(long offset);
            };
            """;

    private Builder library(String source) throws Exception {
        Path path = Files.createDirectories(root.resolve("src/main/cpp"));
        Files.writeString(path.resolve("sample.idl"), source);
        var sdk = Builder.library(root.toFile(), "sample", "demo.sample", "Sample.hpp")
                .coreSource(root.resolve("core").toFile()).baseSource(root.resolve("base").toFile());
        for (var backend : LibraryBackend.values()) sdk.adapterSource(backend, root.resolve(backend.getDirectory()).toFile());
        return sdk;
    }

    private static void target(Builder sdk, String name) {
        sdk.ffm(name, f -> {
            f.cmake("-DBUILD_SHARED_LIBS=ON");
            f.windows();
        });
    }

    private String binding() throws Exception {
        return Files.readString(root.resolve("ffm/demo/sample/natives/SampleNatives.java"));
    }

    @Test void onePolicyAcrossBuildsAndNoRuntimeSelector() throws Exception {
        var sdk = library(IDL);
        assertThrows(IllegalArgumentException.class, () -> sdk.ffm(f -> f.logMethod(true)));
        var seen = new ArrayList<String>();
        sdk.shared(shared -> shared.ffm(f -> {
            f.criticalAccessors(true);
            f.criticalMethodListener(m -> {
                seen.add(m.key());
                if (m.key().equals("Counter.read(I)I")) return CriticalMode.ENABLE;
                if (m.name().equals("setNumber")) return CriticalMode.DISABLE;
                return CriticalMode.INHERIT;
            });
        }));
        target(sdk,"release");
        var first = sdk.plan();
        assertEquals(1, seen.stream().filter("Counter.read(I)I"::equals).count());
        try (var out = new ObjectOutputStream(new ByteArrayOutputStream())) {
            out.writeObject(first.bindings());
        }
        Path output = first.generateBindings().toPath();
        var java = binding();
        assertEquals(2, java.lines().filter(l -> l.contains("private static final MethodHandle") && l.contains("critical(false)")).count());
        assertFalse(java.contains("debug") || java.contains("_ffm_config") || java.contains("GenerationDebugListener"));
        var recipe = RecipeIO.read(output.resolve("recipe/binding.json"));
        assertTrue(recipe.settings().calls().get("Counter.read(I)I").critical());
        assertFalse(recipe.settings().calls().containsKey("Counter.read()I"));
        compile(root.resolve("ffm"));
        Path binary = root.resolve("classes/demo/sample/natives/SampleNatives.class");
        byte[] release = Files.readAllBytes(binary);
        target(sdk,"debug");
        sdk.generate();
        assertEquals(java, binding());
        compile(root.resolve("ffm"));
        assertArrayEquals(release, Files.readAllBytes(binary));
        sdk.shared(s -> s.ffm(f -> { f.clearCriticalMethodListener(); f.criticalAccessors(false); }));
        sdk.generate();
        assertFalse(binding().contains("Linker.Option.critical"));
    }

    @Test void rejectsUnsafeAndUnknownSelections() throws Exception {
        var sdk = library(IDL);
        target(sdk, "custom");
        sdk.shared(s -> s.ffm(f -> f.criticalMethodListener(m -> CriticalMode.ENABLE)));
        assertTrue(assertThrows(IllegalArgumentException.class, sdk::plan).getMessage().contains("lifecycle"));
        sdk.shared(s -> s.ffm(f -> {
            f.clearCriticalMethodListener();
            f.directBuffer("Counter.read()I","missing");
        }));
        assertThrows(IllegalArgumentException.class, sdk::plan);
        sdk.shared(s -> s.ffm(f -> f.removeDirectBuffer("Counter.read()I","missing")));
        sdk.generate();
        assertThrows(IllegalArgumentException.class, () -> sdk.shared(s -> s.ffm(f -> f.cStringReturn("title",0))));
    }

    @Test void symbolMapAndHelpersDoNotSurviveDisabling() throws Exception {
        var sdk = library(IDL);
        target(sdk, "release");
        sdk.shared(s -> s.ffm(f -> {
            f.obfuscateSymbols(true);
            f.symbolMap(true);
            f.symbolSalt("one");
            f.nativeUtils(true);
            f.downcallHelper(true);
        }));
        Path output = sdk.generate().toPath();
        var map = root.resolve("build/reports/jparser/ffm/FFMGlue.mapping.txt");
        var first = Files.readString(map);
        var recipe = RecipeIO.read(output.resolve("recipe/binding.json"));
        for (var op : recipe.operations()) {
            String export = recipe.ffmSymbol(op);
            assertTrue(first.contains(export + " = demo.sample.Counter#"));
            assertTrue(binding().contains("\"" + export + "\""));
            assertTrue(Files.readString(output.resolve("abi/include/sample/abi.h")).contains(export + "("));
        }
        sdk.shared(s -> s.ffm(f -> f.symbolSalt("two")));
        sdk.generate();
        assertNotEquals(first, Files.readString(map));
        var utils = root.resolve("ffm/demo/sample/NativeUtils.java");
        assertTrue(Files.exists(utils));
        sdk.shared(s -> s.ffm(f -> {
            f.inheritSymbolNames();
            f.symbolMap(false);
            f.nativeUtils(false);
            f.downcallHelper(false);
        }));
        sdk.generate();
        assertFalse(Files.exists(utils) || Files.exists(map));
    }

    @Test void sharedApiCompilesWithMixedPackagesAndStorage() throws Exception {
        var sdk = library(IDL + """

                interface Parent {
                    long number();
                };

                interface Child {
                    void Child();
                };

                Child implements Parent;
                """);
        target(sdk, "release");
        sdk.shared(s -> s.finalClass(false).finalClass("Counter", true).subPackage("Counter", "state")
                .subPackage("Child", "objects").manualOwnership("Counter").generationDebugListener(true)
                .nativeHelpers("NativeInt", "NativeLong", "NativeFloat3", "NativeString", "NativeIntArray"));
        sdk.generate();
        for (String source : List.of("core", "ffm")) {
            assertTrue(Files.readString(root.resolve(source + "/demo/sample/state/Counter.java")).contains("final class Counter"));
            compile(root.resolve(source));
        }
        sdk.finalClass("Parent", true);
        assertThrows(IllegalArgumentException.class, sdk::plan);
    }

    private void compile(Path dir) throws Exception {
        var options = new ArrayList<>(List.of("-d", root.resolve("classes").toString()));
        try (var files = Files.walk(dir)) {
            files.filter(f -> f.toString().endsWith(".java")).map(Path::toString).forEach(options::add);
        }
        var loader = root.resolve("NativeLibraries.java");
        Files.writeString(loader, """
                package com.github.xpenatan.jparser.runtime;
                public class NativeLibraries {
                    public static void load(Class<?> type, String name, boolean jni, java.util.function.Consumer<String> load) {}
                }
                """);
        options.add(loader.toString());
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null,null,null,options.toArray(String[]::new)));
    }

    @Test void sharedFfmDoesNotSelectABuildOrLeaveReports() throws Exception {
        Path output = root.resolve("other-output");
        var sdk = library(IDL).buildDirectory(output.toFile());
        target(sdk, "release");
        sdk.shared(s -> s.ffm(f -> f.symbolMap(true)));
        var plan = sdk.plan();
        var generated = plan.generateBindings();
        var report = output.resolve("reports/jparser/ffm/FFMGlue.mapping.txt");
        assertTrue(Files.exists(report));
        assertTrue(plan.bindings().current(generated));
        Files.delete(report);
        assertFalse(plan.bindings().current(generated));
        plan.generateBindings();

        var jni = library(IDL).buildDirectory(output.toFile());
        jni.shared(s -> s.ffm(f -> {
            f.symbolMap(true);
            f.criticalMethodListener(m -> fail("FFM is disabled"));
        }));
        jni.jni("release", t -> {
            t.cmake("-DBUILD_SHARED_LIBS=ON");
            t.windows();
        });
        jni.generate();
        assertFalse(Files.exists(report));
        assertFalse(Files.exists(root.resolve("ffm/demo/sample/Counter.java")));
        assertTrue(Files.exists(root.resolve("jni/demo/sample/Counter.java")));
    }

    @Test void ownedInputCannotAlsoBeBorrowed() throws Exception {
        var sdk = library("""
                interface Label {
                    void Label();
                    void retain(DOMString text); //[-OWNED_STRING=text]
                };
                """);
        target(sdk, "release");
        String key = "Label.retain(Ljava/lang/String;)V";
        sdk.shared(s -> s.ffm(f -> f.cStringInput(key, "text")));
        assertThrows(IllegalArgumentException.class, sdk::plan);
        sdk.shared(s -> s.ffm(f -> f.removeCStringInput(key, "text")));
        var recipe = RecipeIO.read(sdk.generate().toPath().resolve("recipe/binding.json"));
        assertTrue(recipe.settings().ownedStrings().get(key).contains("text"));
        sdk.ownedString(key, "missing");
        assertThrows(IllegalArgumentException.class, sdk::plan);
    }

    @Test void helpersAndCharacterMappingsAreExplicit() throws Exception {
        var sdk = library("""
                interface Text {
                    void Text();
                    unsigned short echo(unsigned short unit);
                };
                """);
        target(sdk, "release");
        sdk.generate();
        Path text = root.resolve("ffm/demo/sample/Text.java");
        assertTrue(Files.readString(text).contains("short echo(short unit)"));
        sdk.shared(s -> s.javaChar("Text.echo(S)S", "unit").javaCharReturn("Text.echo(S)S"));
        for (String name : List.of("NativeInt", "NativeLong", "NativeFloat", "NativeDouble")) {
            sdk.nativeHelpers(name, name + "2", name + "3", name + "4", name + "Array");
        }
        sdk.nativeHelpers("NativeBool", "NativeBoolArray", "NativeByte", "NativeByteArray", "NativeString");
        sdk.generate();
        assertTrue(Files.readString(text).contains("char echo(char unit)"));
        assertTrue(binding().contains("JAVA_CHAR"));
        compile(root.resolve("ffm"));
        sdk.nativeHelpers("Text");
        assertThrows(IllegalArgumentException.class, sdk::plan);
    }

    @Test void nativeOverrideOnlyAffectsFfm() throws Exception {
        var sdk = library(IDL);
        target(sdk,"release");
        var base = Files.createDirectories(root.resolve("base"));
        Files.writeString(base.resolve("Manual.java"), """
                class Manual {
                    /*[-CPP;-NATIVE]
                        return 1;
                    */
                    /*[-FFM;-NATIVE]
                        return 2;
                    */
                    static native int value();
                }
                """);
        var output = sdk.generate().toPath();
        assertTrue(Files.readString(output.resolve("ffm/cpp/sample_ffm.cpp")).contains("return 2;"));
        assertTrue(Files.readString(output.resolve("abi/src/sample.cpp")).contains("return 1;"));
    }
}
