package com.github.xpenatan.jparser.model;

import static org.junit.jupiter.api.Assertions.*;
import com.github.xpenatan.jparser.generator.CommonGenerator;
import java.nio.file.*;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LibraryReaderTest {
    @TempDir Path root;

    private Path fixture(Path dir,String body) throws Exception {
        Files.createDirectories(dir.resolve("base/src/main/java"));
        Files.writeString(dir.resolve("base/src/main/java/MathOps.java"),body);
        return dir;
    }

    private Recipe read(Path dir) throws Exception {
        return LibraryReader.read(dir, new LibraryDefinition("math","game.math","Maths",1,"math/math.h",null,
                "base/src/main/java",java.util.Map.of(),java.util.Map.of(),java.util.List.of(),java.util.List.of(),"",false));
    }

    @Test
    void overloadsAndLocationsSurviveAReproducibleRoundTrip() throws Exception {
        String source="""
                package game.math;
                class MathOps {
                    /*[-JS;-NATIVE]
                     return left + 1;
                    */
                    static native int sum(int left);
                    /*[-JS;-NATIVE]
                     return left + 2;
                    */
                    static native int sum(short left);
                }
                """;
        var first=read(fixture(root.resolve("first"),source));
        var second=read(fixture(root.resolve("second"),source));
        Path a=root.resolve("a/r.json"), b=root.resolve("b/r.json");
        RecipeIO.write(a,first); RecipeIO.write(b,second);
        assertArrayEquals(Files.readAllBytes(a),Files.readAllBytes(b));
        assertEquals(first,RecipeIO.read(a));
        assertNotEquals(first.operations().get(0).symbol(),first.operations().get(1).symbol());
        assertEquals("return left + 2;",first.operations().get(1).block("JS","NATIVE").body());
        Files.writeString(a,Files.readString(a).replace("return left + 2;","return left + 3;"));
        assertTrue(assertThrows(IllegalArgumentException.class,()->RecipeIO.read(a)).getMessage().contains("binding digest"));
    }

    @Test
    void readsWebIdlContractsFromTheOperationAndParameter() throws Exception {
        Path idl = root.resolve("math.idl");
        var definition = new LibraryDefinition("math", "game.math", "Maths", 1, "math/math.h",
                "math.idl", "../base/src/main/java", java.util.Map.of(), java.util.Map.of(),
                java.util.List.of(), java.util.List.of(), "", false);
        Files.writeString(idl, """
                interface MathOps {
                    /* @jparser Status */ void write(/* @jparser MinBytes=12 */ [Ref] NativeBytes out);
                };

                /* @jparser JavaType="ByteBuffer" */
                interface NativeBytes {
                };
                """);
        var operation = LibraryReader.read(root, definition).operations().get(0);
        assertTrue(operation.status());
        assertEquals(12, operation.parameters().get(0).minBytes());

        Files.writeString(idl, """
                interface MathOps {
                    void write(/* @jparser MinBytes=0 */ long value);
                };
                """);
        var wrongType = assertThrows(IllegalArgumentException.class, () -> LibraryReader.read(root, definition));
        assertTrue(wrongType.getMessage().contains("MinBytes requires a ByteBuffer"));
        Files.writeString(idl, "callback ArrayCallback = long[] (long[] values);");
        var unsupported = assertThrows(IllegalArgumentException.class, () -> LibraryReader.read(root, definition));
        assertTrue(unsupported.getMessage().contains("JSImplementation"));

        Files.writeString(idl, """
                interface MathOps {
                    /* @jparser Status */ long value();
                };
                """);
        var wrongReturn = assertThrows(IllegalArgumentException.class, () -> LibraryReader.read(root, definition));
        assertTrue(wrongReturn.getMessage().contains("Status return requires a void Java result"));
    }

    @Test
    void bindsTheBaseOverrideToTheMatchingIdlOverload() throws Exception {
        Files.writeString(root.resolve("math.idl"), """
                interface MathOps {
                    static long sum(long left);
                    /* @jparser JavaName="sum" */
                    [BindTo="sum"] static long sumShort(short left);
                };
                """);
        fixture(root, """
                class MathOps {
                    /*[-JS;-NATIVE] return left + 3; */
                    static native int sum(short left);
                }
                """);
        var definition = new LibraryDefinition("math", "game.math", "Maths", 1, "math/math.h",
                "math.idl", "base/src/main/java", Map.of("MathOps.sum(S)I", "provided_sum"),
                Map.of("MathOps.sum(I)I", "nativeSum"), List.of(), List.of(), "", false);

        var operations = LibraryReader.read(root, definition).operations();
        assertEquals(List.of("MathOps.sum(I)I", "MathOps.sum(S)I"), operations.stream().map(Recipe.Operation::key).toList());
        assertEquals("jp_math_v1_sum_pI", operations.get(0).symbol());
        assertEquals("nativeSum", operations.get(0).nativeName());
        assertNull(operations.get(0).block("JS", "NATIVE"));
        assertEquals("provided_sum", operations.get(1).symbol());
        assertEquals("return left + 3;", operations.get(1).block("JS", "NATIVE").body());
    }

    @Test
    void classIncludesAreEmittedOnceBeforeFunctionsInTheMatchingLanguage() throws Exception {
        fixture(root, """
                /*[-CPP;-INCLUDE]
                    #include <algorithm>
                */
                class MathOps {
                    /*[-C;-INCLUDE]
                        #include <math/c_api.h>
                        #include "details.h"
                    */
                    /*[-C;-NATIVE] return x; */
                    static native int value(int x);
                }
                """);
        var definition = new LibraryDefinition("math", "game.math", "Maths", 1, "math/Math.hpp", null,
                "base/src/main/java", Map.of(), Map.of(), List.of(), List.of(), "", false, "math/c_api.h");
        var recipeFile = root.resolve("recipe.json");
        RecipeIO.write(recipeFile, LibraryReader.read(root, definition));
        var recipe = RecipeIO.read(recipeFile);
        assertEquals(List.of("<math/c_api.h>", "\"details.h\""), recipe.cIncludes());
        assertEquals(List.of("<math/Math.hpp>", "<algorithm>"), recipe.cppIncludes());
        new CommonGenerator().generate(recipe, root);
        String c = Files.readString(root.resolve("abi/src/math_bindings.c"));
        assertTrue(c.startsWith("#include <math/abi.h>\n#include <math/c_api.h>\n#include \"details.h\"\n\nint32_t"));
        assertFalse(c.contains("Math.hpp"));
        String cpp = Files.readString(root.resolve("abi/src/math.cpp"));
        assertTrue(cpp.startsWith("#include <math/abi.h>\n#include <math/Math.hpp>\n#include <algorithm>\n"));
        assertFalse(cpp.contains("details.h"));
        Files.writeString(recipeFile, Files.readString(recipeFile).replace("<algorithm>", "algorithm"));
        var invalid = assertThrows(IllegalArgumentException.class, () -> RecipeIO.read(recipeFile));
        assertTrue(invalid.getMessage().contains("Invalid native header list"));
    }

    @Test
    void methodIncludesAndMisplacedClassIncludesNameTheFix() throws Exception {
        String methodInclude = """
                class MathOps {
                    /*[-C;-NATIVE]
                        #include <math/math.h>
                        return 0;
                    */
                    static native int value();
                }
                """;
        var misplaced = """
                class MathOps {
                    static int constant;
                    /*[-CPP;-INCLUDE] #include <algorithm> */
                    static native int value();
                }
                """;
        for (var source : List.of(methodInclude, misplaced)) {
            fixture(root, source);
            var failure = assertThrows(IllegalArgumentException.class, () -> read(root));
            assertTrue(failure.getMessage().contains("at the top of the class"), failure.getMessage());
        }
    }

    @Test
    void authoredCStatusUsesOnlyTheReturnedCode() throws Exception {
        Files.writeString(root.resolve("math.idl"), """
                interface MathOps {
                    /* @jparser Status */ static void checked(long value);
                };
                """);
        fixture(root, """
                class MathOps {
                    /*[-C;-NATIVE]
                        return value < 0;
                    */
                    static native void checked(int value);
                }
                """);
        var definition = new LibraryDefinition("math", "game.math", "Maths", 1, "math/math.h",
                "math.idl", "base/src/main/java", Map.of(), Map.of(), List.of(), List.of(), "", false);
        Path output = root.resolve("generated");
        var model = LibraryReader.read(root, definition);
        new CommonGenerator().generate(model, output);
        new com.github.xpenatan.jparser.jni.JniGenerator().generate(model, output);
        String c = Files.readString(output.resolve("abi/src/math_bindings.c"));
        assertTrue(c.startsWith("#include <math/abi.h>\n#include <math/math.h>\n"));
        String java = Files.readString(output.resolve("java/game/math/Maths.java"));
        assertFalse(c.contains("take_error"));
        assertFalse(java.contains("TakeError"));
        assertTrue(java.contains("if (__jpStatus != 0) throw new com.github.xpenatan.jparser.api.JParserException("));
    }

    @Test
    void schemaTwoPreservesTheAuthoredCExceptionConvention() throws Exception {
        var current = read(fixture(root, """
                class MathOps {
                    /*[-C;-NATIVE] return x; */
                    static native int value(int x);
                }
                """));
        Path file = root.resolve("legacy.json");
        RecipeIO.write(file, current);
        String previousFingerprint = RecipeIO.digest(String.join("\n", "c:1",
                "cdecl;int64-handles;fingerprint;thread-local-take-error-v1",
                "jp_math_v1_value(int32_t)->int32_t STATIC (I)I status=false"));
        assertNotEquals(previousFingerprint, current.abiFingerprint());
        String legacy = Files.readString(file)
                .replace("\"schema\": " + Recipe.SCHEMA, "\"schema\": 2")
                .replace(current.abiFingerprint(), previousFingerprint);
        Files.writeString(file, legacy);

        Path output = root.resolve("generated");
        var model = RecipeIO.read(file);
        new CommonGenerator().generate(model, output);
        new com.github.xpenatan.jparser.jni.JniGenerator().generate(model, output);
        assertTrue(Files.readString(output.resolve("abi/src/math_bindings.c")).contains("(void)jp_math_v1_take_error();"));
        assertTrue(Files.readString(output.resolve("java/game/math/Maths.java")).contains("MathNatives.nJParserMathTakeError()"));
    }

    @Test
    void readsVersionOneRecipesWithBackendSpecificNativeBodies() throws Exception {
        var dir = fixture(root, "class MathOps { /*[-JS;-NATIVE] return x; */ static native int value(int x); }");
        var file = root.resolve("legacy.json");
        var current = read(dir);
        RecipeIO.write(file, current);
        var legacy = Files.readString(file)
                .replace(current.abiFingerprint(), RecipeIO.fingerprint(1, current.abiMajor(), current.operations(), current.dependencies()))
                .replace("\"schema\": " + Recipe.SCHEMA, "\"schema\": 1")
                .replace("\"target\": \"JS\"", "\"target\": \"TEAVM\"");
        Files.writeString(file, legacy);
        var recipe = RecipeIO.read(file);
        assertEquals(1, recipe.schema());
        assertEquals("return x;", recipe.operations().get(0).webBody().body());
    }

    @Test
    void badDirectivesIdentifyTheirAuthoringSite() throws Exception {
        String[] cases = {
            "/*[-C;-NATIVE] return 0; */ /*[-CPP;-NATIVE] return 1; */ static native int f();",
            "/*[-JS;-ADD] void f() {} */ static native int f();",
            "/*[-JNI;-NATIVE] return 0; */ static native int f();",
            "/*[-UNKNOWN;-NATIVE] return 0; */ static native int f();",
            "/*[-C;-NATIVE] return 0; */ /*[-C;-NATIVE] return 1; */ static native int f();",
            "/*[-C;-NATIVE] return 0; */ int orphan; static native int f();",
            "/*[-JNI;-REMOVE] */ public static native int f();"
        };
        for (String invalid : cases) {
            var file=fixture(root,"class MathOps {\n"+invalid+"\n}");
            String error=assertThrows(IllegalArgumentException.class,()->read(file)).getMessage();
            assertTrue(error.contains("MathOps.java:2"),error);
        }
    }

    @Test
    void missingAndIncompatibleSchemaAreDiagnosedBeforeEmission() throws Exception {
        var file=fixture(root,"class MathOps { static native int f(int left); }");
        var recipe=read(file);
        Path json=root.resolve("resolved/binding.json");
        RecipeIO.write(json,recipe);
        Files.writeString(json,Files.readString(json).replace("\"abiMajor\": 1","\"abiMajor\": 2"));
        assertTrue(assertThrows(IllegalArgumentException.class,()->RecipeIO.read(json)).getMessage().contains("ABI fingerprint"));
        Files.writeString(json,"{\"schema\":999}");
        assertTrue(assertThrows(IllegalArgumentException.class,()->RecipeIO.read(json)).getMessage().contains("schema"));
    }
}
