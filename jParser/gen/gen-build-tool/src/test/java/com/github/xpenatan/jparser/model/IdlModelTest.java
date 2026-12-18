package com.github.xpenatan.jparser.model;

import com.github.xpenatan.jparser.generator.CommonGenerator;
import com.github.xpenatan.jparser.idl.IdlParser;
import com.github.xpenatan.jparser.idl.model.IdlAttribute;
import com.github.xpenatan.jparser.idl.model.IdlClass;
import com.github.xpenatan.jparser.idl.model.IdlConstructor;
import com.github.xpenatan.jparser.idl.model.IdlEnum;
import com.github.xpenatan.jparser.idl.model.IdlMethod;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class IdlModelTest {
    @TempDir Path root;

    @Test
    void keepsAuthoredMembersAndResolvesTheParsedFileIntoGeneratedClasses() throws Exception {
        var file = IdlParser.parse("counter.idl", """
                interface Counter {
                    void Counter(optional long initial);
                    attribute long value;
                    static readonly attribute Mode mode;
                    /* @jparser JavaName="sum" */
                    [BindTo="add"] long addValue(unsigned long amount, optional long offset);
                };

                enum Mode {
                    "Mode::Off",
                    "Mode::On"
                };

                [NoDelete]
                interface Empty {
                };
                """);

        assertEquals(List.of(IdlClass.class, IdlEnum.class, IdlClass.class),
                file.declarations().stream().map(Object::getClass).toList());
        var counter = file.classes().get(0);
        assertEquals(List.of(IdlConstructor.class, IdlAttribute.class, IdlAttribute.class, IdlMethod.class),
                counter.members().stream().map(Object::getClass).toList());
        assertTrue(counter.constructors().get(0).parameters().get(0).optional());
        assertEquals("value", counter.attributes().get(0).name());
        var mode = counter.attributes().get(1);
        assertTrue(mode.readOnly());
        assertTrue(mode.isStatic());
        var add = counter.methods().get(0);
        assertEquals("addValue", add.name());
        assertEquals("unsigned long", add.parameters().get(0).type().name());
        assertEquals("sum", add.value("JavaName"));
        assertTrue(add.extendedAttributes().get(0).hint());
        assertFalse(add.extendedAttributes().get(1).hint());
        assertEquals(5, add.range().line());
        assertTrue(file.classes().get(1).members().isEmpty());
        assertEquals("Mode::On", file.enums().get(0).values().get(1).value());

        var definition = new LibraryDefinition("counter", "demo.counter", "Counters", 1, "Counter.hpp",
                "counter.idl", "base", Map.of(), Map.of(), List.of(), List.of(), "", false);
        var bindings = LibraryReader.readBindings(root, definition, file);
        var ops = bindings.recipe().forOwner("Counter");
        assertEquals(List.of("create", "create", "getValue", "setValue", "getMode", "sum", "sum", "destroy"),
                ops.stream().map(Recipe.Operation::name).toList());
        assertEquals(Recipe.MemberKind.READ_FIELD, ops.get(2).member().kind());
        assertEquals("add", ops.get(5).member().name());
        assertEquals(file.text(), bindings.binderInput().idl());
        new CommonGenerator().generate(bindings.recipe(), root);
        String java = Files.readString(root.resolve("api/java/demo/counter/Counter.java"));
        assertTrue(java.contains("int getValue()"));
        assertTrue(java.contains("int sum(int amount, int offset)"));
    }

    @Test
    void retainsTheContentsOfTransferAndCallbackInterfaces() {
        var file = IdlParser.parse("callbacks.idl", """
                /* @jparser JavaType="ByteBuffer" */
                interface Bytes {
                    void Bytes();
                    void append(octet value);
                };

                interface Listener {
                };

                [JSImplementation="Listener"]
                interface ListenerImpl {
                    void ListenerImpl();
                    void invoke([Ref] Bytes bytes, Item? owner);
                };

                interface Item {
                };
                """);
        var bytes = file.classes().get(0);
        assertEquals("ByteBuffer", bytes.value("JavaType"));
        assertEquals("append", bytes.methods().get(0).name());
        assertEquals(1, bytes.constructors().size());
        var callback = file.classes().get(2);
        assertEquals("Listener", callback.value("JSImplementation"));
        var params = callback.methods().get(0).parameters();
        assertTrue(params.get(0).has("Ref"));
        assertTrue(params.get(1).type().nullable());
        assertTrue(file.textOf(callback).startsWith("[JSImplementation="));
    }

    @Test
    void resolvesForwardTransferMappingsFromTheModelAndReportsCyclesAtTheirSource() throws Exception {
        String source = """
                interface TextOps {
                    static void send(Text value);
                };

                /* @jparser JavaType="Message" */
                interface Text {
                };

                /* @jparser JavaType="NativeText" */
                interface Message {
                };
                """;
        var definition = new LibraryDefinition("text", "demo.text", "TextApi", 1, "Text.hpp",
                "text.idl", "base", Map.of(), Map.of(), List.of(), List.of(), "", false);
        var file = IdlParser.parse("text.idl", source);
        var bindings = LibraryReader.readBindings(root, definition, file);
        assertEquals("Text", file.classes().get(0).methods().get(0).parameters().get(0).type().name());
        assertEquals("String", bindings.recipe().forOwner("TextOps").get(0).parameters().get(0).javaType());
        assertTrue(bindings.binderInput().idl().contains("interface NativeText {"));

        var cyclic = IdlParser.parse("text.idl", source.replace("JavaType=\"NativeText\"", "JavaType=\"Text\""));
        var error = assertThrows(IllegalArgumentException.class, () -> LibraryReader.readBindings(root, definition, cyclic));
        assertTrue(error.getMessage().contains("text.idl:9: Circular Java type mapping for Text"));
    }

    @Test
    void normalizesLegacyInheritanceAndHandlesChildrenDeclaredFirst() throws Exception {
        var text = """
                interface Leaf : Child {
                    void Leaf();
                };

                interface Child {
                    long score(long boost);
                };

                [NoDelete]
                interface Base {
                    long score();
                };

                Child implements Base;
                """;
        var definition = new LibraryDefinition("inheritance", "demo.types", "Types", 1, "Types.hpp",
                "types.idl", "base", Map.of(), Map.of(), List.of(), List.of(), "", false);
        var file = IdlParser.parse("types.idl", text);
        var bindings = LibraryReader.readBindings(root, definition, file);
        assertTrue(file.textOf(file.classes().get(0)).startsWith("interface Leaf : Child"));
        assertFalse(bindings.binderInput().idl().contains(": Child"));
        assertTrue(bindings.binderInput().idl().contains("Leaf implements Child;"));
        assertEquals("Base", bindings.recipe().upcast("Child").member().name());
        assertFalse(bindings.recipe().upcast("Leaf").exposed());
        new CommonGenerator().generate(bindings.recipe(), root);
        assertTrue(Files.readString(root.resolve("api/java/demo/types/Leaf.java")).contains("class Leaf extends Child"));
        assertTrue(Files.readString(root.resolve("api/java/demo/types/Child.java")).contains("class Child extends Base"));
        assertTrue(Files.readString(root.resolve("abi/src/inheritance.cpp")).contains("static_cast<Base*>"));
        var incompatible = IdlParser.parse("types.idl", text.replace("long score(long boost)", "double score()"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> LibraryReader.readBindings(root, definition, incompatible))
                .getMessage().contains("Incompatible override"));
        for (String broken : List.of(text.replace("implements Base", "implements Missing"),
                text + "Base implements Leaf;", text + "Leaf implements Base;")) {
            assertTrue(assertThrows(IllegalArgumentException.class, () -> IdlParser.parse("types.idl", broken))
                    .getMessage().startsWith("types.idl:"));
        }
    }

    @Test
    void distinguishesRawPointersFromVectorTransfersAndValidatesArrayMetadata() throws Exception {
        String source = """
                interface Arrays {
                    static void mix([Const] long[] input, float[] output, long count);
                    static void update(/* @jparser Count="size" */ short[] data, long size);
                    static void change([Ref] NativeInts data);
                };
                """;
        var model = recipe(source);
        var methods = model.forOwner("Arrays");
        var raw = methods.get(0);
        assertEquals("([I[FI)V", raw.descriptor());
        assertEquals("(Ljava/nio/ByteBuffer;Ljava/nio/ByteBuffer;I)V", raw.publicForms().get(1).descriptor());
        assertEquals("count", raw.parameters().get(0).count());
        assertTrue(raw.parameters().get(0).reference().inputOnly());
        assertFalse(raw.parameters().get(1).reference().inputOnly());
        assertEquals("size", methods.get(1).parameters().get(0).count());
        assertEquals(1, methods.get(2).publicForms().size());
        new CommonGenerator().generate(model, root);
        String cpp = Files.readString(root.resolve("abi/src/types.cpp"));
        assertTrue(cpp.contains("Arrays::mix(__array_input.data(), __array_output.data(), count)"));
        assertTrue(cpp.contains("Arrays::change(__array_data)"));
        assertFalse(cpp.contains("jp_copy_array(input"));
        assertTrue(cpp.contains("jp_copy_array(output"));
        for (String invalid : List.of(source.replace("long size", "double size"),
                source.replace("short[] data", "short data"), source.replace("void mix", "long[] mix"),
                source.replace("float[] output", "[Value] float[] output"))) {
            assertTrue(assertThrows(IllegalArgumentException.class, () -> recipe(invalid))
                    .getMessage().startsWith("types.idl:"));
        }
    }

    private Recipe recipe(String source) throws Exception {
        var definition = new LibraryDefinition("types", "demo.types", "Types", 1, "Types.hpp",
                "types.idl", "base", Map.of(), Map.of(), List.of(), List.of(), "", false);
        return LibraryReader.readBindings(root, definition, IdlParser.parse("types.idl", source)).recipe();
    }

    @Test
    void rejectsInvalidBinderShapesBeforeCompiling() {
        for (String bad : List.of(
                "[Operator=\"!\"] long f(long x);",
                "[Operator=\"+\"] static long f(long x);",
                "[Operator=\"-\"] long f();",
                "[Operator=\"+\"] long f(long x, long y);",
                "[Operator=\"+\"] long f(optional long x);",
                "[BoundsChecked] attribute long field;",
                "void f(long x);\n    void f(double x);",
                "void f(optional long x);\n    void f();")) {
            String source = "interface Item {\n    " + bad + "\n};";
            var error = assertThrows(IllegalArgumentException.class, () -> recipe(source), bad);
            assertTrue(error.getMessage().startsWith("types.idl:" + (bad.contains("\n") ? 3 : 2)), error.getMessage());
        }
        assertTrue(assertThrows(IllegalArgumentException.class, () -> recipe("""
                [NoDelete]
                interface Item {
                    void Item();
                };
                """)).getMessage().contains("Invalid owned constructor"));
    }

    @Test
    void separatesEnumExportsFromJavaNamesAndRetainsOptionalLiterals() throws Exception {
        String source = """
                /* @jparser SubPackage="enums" */
                enum Choice {
                    /* @jparser JavaName="First" */
                    "Native::ONE"
                };

                interface Item {
                    /* @jparser Skip */
                    static long internal();
                    static Choice read(optional long index = 3);
                };
                """;
        var choice = recipe(source);
        assertEquals("demo.types.enums.Choice", choice.enumTypes().get(0).javaType());
        assertEquals(List.of("Native::ONE"), choice.enumTypes().get(0).enumValues());
        assertEquals(List.of("read", "read"), choice.forOwner("Item").stream().map(Recipe.Operation::name).toList());
        var file = IdlParser.parse("types.idl", source);
        assertEquals("First", file.enums().get(0).values().get(0).javaName());
        assertEquals("3", file.classes().get(0).methods().get(1).parameters().get(0).defaultValue());
        assertTrue(assertThrows(IllegalArgumentException.class, () -> recipe(source + """
                enum Other {
                    "Native::ONE"
                };
                """)).getMessage().contains("Overlapping Binder enum export"));
    }

    @Test
    void preservesNamedVirtualMethodsAndDispatchOrderInThePublishedRecipe() throws Exception {
        String source = """
                [Prefix="Events::"]
                interface Listener {
                    long sum(long a, long b);
                };

                [JSImplementation="Listener"]
                interface ListenerImpl {
                    void ListenerImpl();
                    [Const] unsigned long compute(unsigned long bits);
                    void receive([Ref] Item item, Item? other);
                };

                ListenerImpl implements Listener;

                interface Item {
                    void Item();
                    void listen(Listener listener);
                };
                """;
        var model = recipe(source);
        var path = root.resolve("recipe/binding.json");
        RecipeIO.write(path, model);
        var saved = RecipeIO.read(path);
        assertEquals(model, saved);
        assertEquals(1, saved.callbacks().size());
        var cb = saved.callbacks().get(0);
        assertEquals("Listener", cb.base());
        assertEquals("demo.types.ListenerImpl", cb.javaName());
        assertEquals(List.of("compute", "receive"), cb.methods().stream().map(Recipe.CallbackMethod::name).toList());
        assertTrue(cb.methods().get(0).constant());
        assertFalse(cb.methods().get(1).constant());
        assertEquals("unsigned long", cb.methods().get(0).idlResult());
        assertEquals("Ref", cb.methods().get(1).idlParameters().get(0).passing());
        assertTrue(cb.methods().get(1).parameters().get(1).reference().nullable());
        assertNotEquals(saved.apiFingerprint(), recipe(source.replace("compute", "evaluate")).apiFingerprint());
        new CommonGenerator().generate(saved, root);
        var cpp = Files.readString(root.resolve("abi/src/types.cpp"));
        assertTrue(cpp.contains("final : public Listener"));
        assertTrue(cpp.contains("uint32_t compute(uint32_t v0) const override"));
        assertTrue(cpp.contains("void receive(Item& v0, Item* v1) override"));
        assertTrue(cpp.contains("dispatch(0)") && cpp.contains("dispatch(1)"));
        for (String invalid : List.of(source.replace("void receive", "void compute"),
                source.replace("void receive", "static void receive"), source.replace("Item? other", "optional Item? other"),
                source.replace("ListenerImpl implements Listener", "ListenerImpl implements Item"))) {
            assertThrows(IllegalArgumentException.class, () -> recipe(invalid));
        }
    }

    @Test
    void rejectsProviderResultsThatMayEscapeWithoutAnOwner() throws Exception {
        String source = """
                interface Provider {
                };

                [JSImplementation="Provider"]
                interface ProviderImpl {
                    void ProviderImpl();
                    /* @jparser Borrowed */
                    Item provide();
                };

                interface Item {
                    void Item();
                    void read(/* @jparser Scoped */ Provider provider);
                };
                """;
        assertEquals("Item", recipe(source).callbacks().get(0).methods().get(0).resultRef().cppType());
        for (String invalid : List.of(source.replace("/* @jparser Borrowed */", ""),
                source.replace("Item provide", "[Value] Item provide"),
                source.replace("Item provide", "[Ref] Item provide"),
                source.replace("Item provide", "Item? provide"),
                source.replace("/* @jparser Scoped */", ""))) {
            assertTrue(assertThrows(IllegalArgumentException.class, () -> recipe(invalid))
                    .getMessage().startsWith("types.idl:"));
        }
    }
}
