package com.github.xpenatan.jparser.generator;

import com.github.xpenatan.jparser.model.Recipe;
import com.github.xpenatan.jparser.model.BufferBinding;
import com.github.xpenatan.jparser.model.NativeType;
import static com.github.xpenatan.jparser.model.Recipe.*;
import static com.github.xpenatan.jparser.generator.Sources.*;
import java.util.stream.Collectors;

/** A binding only forwards to the shared runtime. Native allocation stays paired with its allocator. */
final class NativeMemorySource {
    private NativeMemorySource() {}

    static String facade(Recipe recipe, boolean platform) {
        String type = "com.github.xpenatan.jparser.api.NativeMemory";
        if (!platform) return "    public " + type + " memory() { " + JavaApiSource.STUB.strip() + " }\n\n";
        var queries = new StringBuilder();
        int index = 0;
        for (var op : recipe.bufferProducers()) {
            int command = 16 + index++;
            String accessor = recipe.isBase(op.owner()) ? "native_getAddressAs" + op.owner() : "native_getAddressLong";
            queries.append("        public " + BUFFER + " view" + command + "(" + op.owner() + " owner) {\n"
                    + "            var scope = com.github.xpenatan.jparser.api.NativeBuffer.Scope.of(owner);\n"
                    + "            synchronized (scope) {\n"
                    + "                return query(scope, " + command + ", owner." + accessor + "(" + recipe.bindingClass()
                    + ".native_target()), " + BufferBinding.of(op).write() + ");\n"
                    + "            }\n        }\n");
        }
        return """
                    public @TYPE memory() { return MEMORY; }

                    @ACCESSstatic final BindingMemory MEMORY = new BindingMemory();
                    @ACCESSstatic final class BindingMemory extends @TYPE {
                        private BindingMemory() {}
                @VIEWS
                        @Override protected int domain() { return @BINDING.jParserMemory(); }
                        @Override protected long access(int command, long address, long value) {
                            return @BINDING.@HOOK(command, address, value);
                        }
                    }

                """.replace("@VIEWS", queries).replace("@TYPE", type).replace("@BINDING", recipe.bindingClass())
                .replace("@ACCESS", recipe.splitPackages() ? "public " : "")
                .replace("@HOOK", recipe.memoryOperation().hook());
    }

    private static final String BUFFER = "com.github.xpenatan.jparser.api.NativeBuffer";

    static void overload(StringBuilder source, Recipe recipe, Operation op, boolean platform) {
        var buffer = BufferBinding.of(op);
        if (buffer == null) return;
        if (buffer.producer()) {
            int query = 16 + recipe.bufferProducers().indexOf(op);
            source.append("    public " + BUFFER + " " + op.name() + "Buffer() {\n");
            String body = "return " + recipe.facade() + ".MEMORY.view" + query + "(this);\n";
            source.append(indent(platform ? body : JavaApiSource.STUB, 8)).append("    }\n\n");
            return;
        }
        String pointer = buffer.pointer();
        String args = op.parameters().stream().filter(p -> !p.name().equals(buffer.length()))
                .map(p -> (p.name().equals(pointer) ? BUFFER : p.javaType()) + " " + p.name())
                .collect(Collectors.joining(", "));
        String call = op.parameters().stream().map(p -> {
            if (p.name().equals(pointer)) return "__lease.address()";
            if (p.name().equals(buffer.length())) return p.type() == NativeType.INT ? "__lease.intSize()" : pointer + ".byteSize()";
            return p.name();
        }).collect(Collectors.joining(", "));
        source.append("    public " + op.javaResult() + " " + op.name() + "(" + args + ") {\n");
        String body = "var __lease = " + pointer + ".borrow(" + recipe.facade() + ".MEMORY, " + buffer.write() + ");\ntry {\n"
                + "    " + (op.result() == NativeType.VOID ? "" : "return ") + op.name() + "(" + call + ");\n} finally {\n    __lease.close();\n}\n";
        source.append(indent(platform ? body : JavaApiSource.STUB, 8)).append("    }\n\n");
    }

    private static String queries(Recipe recipe) {
        var result = new StringBuilder();
        int command = 16;
        for (var op : recipe.bufferProducers()) {
            var descriptor = BufferBinding.of(op);
            String data = op.member() == null ? op.nativeName() : op.member().name();
            if (op.member() == null || op.member().kind() == MemberKind.METHOD) data += "()";
            var count = recipe.forOwner(op.owner()).stream().filter(c -> c.name().equals(descriptor.count())
                    && c.parameters().isEmpty() && c.kind() == Kind.INSTANCE).findFirst().orElseThrow();
            String size = count.member() == null ? count.nativeName() : count.member().name();
            if (count.member() == null || count.member().kind() == MemberKind.METHOD) size += "()";
            result.append("""
                    if (command == @COMMAND) {
                        auto* object = reinterpret_cast<@OWNER*>(static_cast<uintptr_t>(address));
                        auto* size = reinterpret_cast<int64_t*>(static_cast<uintptr_t>(value));
                        *size = -1;
                        try {
                            uint64_t count = static_cast<uint64_t>(object->@COUNT);
                            if (count > static_cast<uint64_t>(INT64_MAX) / sizeof(@ELEMENT) || count > SIZE_MAX / sizeof(@ELEMENT)) return 0;
                            auto* data = object->@DATA;
                            *size = static_cast<int64_t>(count * sizeof(@ELEMENT));
                            return reinterpret_cast<uintptr_t>(data);
                        } catch (...) { return 0; }
                    }
                    """.replace("@COMMAND", Integer.toString(command++)).replace("@OWNER", op.owner())
                    .replace("@COUNT", size).replace("@ELEMENT", descriptor.element()).replace("@DATA", data));
        }
        return result.toString().indent(4).strip();
    }

    static String cpp(Recipe recipe, String signature) {
        return """
                #include <jparser/NativeMemory.hpp>
                extern "C" @SIGNATURE {
                    @QUERIES
                    return jparser_memory_v1::access(command, address, value);
                }

                """.replace("@SIGNATURE", signature).replace("@QUERIES", queries(recipe));
    }
}
