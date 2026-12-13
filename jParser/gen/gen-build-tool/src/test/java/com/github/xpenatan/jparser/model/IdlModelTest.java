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
}
