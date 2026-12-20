package com.github.xpenatan.jparser.generator;

import com.github.xpenatan.jparser.model.Recipe;
import com.github.xpenatan.jparser.model.Recipe.Kind;
import com.github.xpenatan.jparser.model.Recipe.Operation;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static com.github.xpenatan.jparser.generator.Sources.*;

final class NativeHandleSource {
    private NativeHandleSource() {
    }

    static void writeHandle(Recipe recipe, String owner, Path directory, boolean platform, boolean ffm) throws IOException {
        var methods = recipe.forOwner(owner).stream().flatMap(op -> op.publicForms().stream()).toList();
        var upcast = recipe.upcast(owner);
        boolean base = recipe.isBase(owner);
        boolean owned = methods.stream().anyMatch(op -> op.kind() == Kind.CREATE);
        if (!base && !owned && methods.stream().noneMatch(op -> op.kind() == Kind.INSTANCE)) {
            return;
        }
        boolean manual = recipe.settings() != null && recipe.settings().ownership().contains(owner);
        boolean leafFinal = recipe.settings() == null || recipe.settings().finalOverrides().getOrDefault(owner,
                !Boolean.FALSE.equals(recipe.settings().finalClasses()));
        var source = new StringBuilder(JavaApiSource.apiPackage(recipe, platform, owner))
                .append(base || !leafFinal ? "public class " : "public final class ").append(owner);
        source.append(" extends ").append(upcast == null ? "com.github.xpenatan.jparser.api.NativeObject" : upcast.member().name()).append(" {\n");
        var listeners = methods.stream().filter(Operation::registersListener).toList();
        if (platform) {
            appendHandle(source, recipe, owner, upcast);
            if (!listeners.isEmpty()) appendCleanup(source, recipe, listeners);
            for (var listener : listeners) source.append("    private long __jp").append(listener.hook()).append(";\n\n");
        } else {
            source.append(base ? (recipe.splitPackages() ? "    protected " : "    ") : "    private ").append(owner).append("() {}\n");
            if (upcast == null) source.append("    protected String jParserTarget() { ").append(JavaApiSource.STUB.strip()).append(" }\n\n");
        }
        if (upcast == null && !recipe.bufferProducers().isEmpty()) {
            source.append("    public void native_invalidateBuffers() { ")
                    .append(platform ? "jParserBufferScope().invalidate();" : JavaApiSource.STUB.strip()).append(" }\n\n");
        }
        if (manual) appendOwnership(source, owner, platform);
        for (var method : methods) {
            if (!method.exposed()) {
                continue;
            }
            if (method.kind() == Kind.INSTANCE) {
                String body = method.registersListener() ? ListenerSupport.setter(recipe, method) : ByteTransfers.publicBody(recipe, method, owner, ffm);
                NativeMemorySource.overload(source, recipe, method, platform);
                if (platform && method.block("JPARSER", "INVALIDATE_BUFFERS") != null)
                    body = "var __scope = jParserBufferScope();\nsynchronized (__scope) {\n    jParserSelf();\n"
                            + "    __scope.invalidate();\n" + indent(body, 4) + "}\n";
                source.append("    public ").append(method.javaResult()).append(" ").append(method.name()).append("(")
                        .append(params(method.parameters())).append(") {\n");
                if (platform) source.append(upcast == null ? "        long self = jParserSelf();\n" : "        jParserSelf();\n");
                source.append(indent(platform ? JavaApiSource.trace(recipe, method) + body : JavaApiSource.STUB, 8)).append("    }\n\n");
            } else if (method.kind() == Kind.DESTROY) {
                if (platform) {
                    source.append("    public void close() {\n        long handle = jParserTakeForClose();\n")
                            .append("        if (handle != 0) ").append(recipe.bindingClass()).append(".").append(method.hook()).append("(handle);\n    }\n\n");
                } else source.append("    public void close() { ").append(JavaApiSource.STUB.strip()).append(" }\n");
                source.append("    public void dispose() { close(); }\n");
            }
        }
        write(directory.resolve(recipe.ownerPackage(owner).replace('.', '/')).resolve(owner + ".java"), source.append("}\n").toString());
    }

    // Each derived layer retains its own address for calls on that C++ type.
    private static void appendHandle(StringBuilder source, Recipe recipe, String owner, Operation upcast) {
        String access = recipe.splitPackages() ? "public " : "";
        String address = "self";
        String assign = "";
        if (upcast != null) {
            source.append("    private final long self;\n\n");
            address = recipe.bindingClass() + "." + upcast.hook() + "(self)";
            assign = " this.self = self;";
        }
        source.append("    ").append(access).append(owner).append("(long self) { super(").append(address).append(");").append(assign).append(" }\n\n")
                .append("    ").append(access).append(owner).append("(long self, com.github.xpenatan.jparser.api.NativeObject parent) { super(")
                .append(address).append(", parent);").append(assign).append(" }\n\n");
        if (upcast == null) {
            source.append("    protected final String jParserTarget() { return ").append(recipe.bindingClass()).append(".jParserTarget(); }\n\n");
        } else {
            source.append("    public long jParserHandle(String target) { jParserCheckTarget(target); return self; }\n\n");
        }
        if (recipe.isBase(owner)) {
            source.append("    ").append(access).append("final long jParserHandleAs").append(owner).append("(String target) { ")
                    .append(upcast == null ? "return super.jParserHandle(target);" : "jParserCheckTarget(target); return self;").append(" }\n\n");
        }
    }

    private static void appendOwnership(StringBuilder source, String owner, boolean platform) {
        for (var method : List.of("boolean native_hasOwnership() { return jParserOwns(); }",
                "void native_releaseOwnership() { jParserRelease(); }",
                "void native_takeOwnership() { jParserTake(); }",
                "void native_reset() { jParserReset(); }",
                "void native_copy(" + owner + " other) { jParserCopy(other); }")) {
            source.append("    public ").append(platform ? method : method.substring(0, method.indexOf('{')) + "{ " + JavaApiSource.STUB.strip() + " }").append("\n");
        }
    }

    private static void appendCleanup(StringBuilder source, Recipe recipe, List<Operation> listeners) {
        source.append("    protected void jParserCheckListeners() {\n");
        source.append("        super.jParserCheckListeners();\n");
        appendChecks(source, recipe, listeners);
        source.append("    }\n\n    protected void jParserDetachListeners() {\n");
        appendDetach(source, listeners);
        source.append("        super.jParserDetachListeners();\n");
        source.append("    }\n\n");
    }

    private static void appendChecks(StringBuilder source, Recipe recipe, List<Operation> listeners) {
        for (var listener : listeners) {
            String slot = "__jp" + listener.hook();
            source.append("        if (").append(slot).append(" != 0 && ").append(recipe.bindingClass()).append(".listenerCurrent(").append(slot)
                    .append(") != 0) throw new com.github.xpenatan.jparser.api.JParserException(\"Cannot close an active callback owner\");\n");
        }
    }

    private static void appendDetach(StringBuilder source, List<Operation> listeners) {
        for (var listener : listeners) {
            source.append("        if (__jp").append(listener.hook()).append(" != 0) ").append(listener.name()).append("(null);\n");
        }
    }
}
