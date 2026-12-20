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
            if (upcast == null) source.append("    protected String native_target() { ").append(JavaApiSource.STUB.strip()).append(" }\n\n");
        }
        if (upcast == null && !recipe.bufferProducers().isEmpty()) {
            source.append("    public void native_invalidateBuffers() { ")
                    .append(platform ? "native_bufferScope().invalidate();" : JavaApiSource.STUB.strip()).append(" }\n\n");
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
                    body = "var __scope = native_bufferScope();\nsynchronized (__scope) {\n    native_getAddressLong();\n"
                            + "    __scope.invalidate();\n" + indent(body, 4) + "}\n";
                source.append("    public ").append(method.javaResult()).append(" ").append(method.name()).append("(")
                        .append(params(method.parameters())).append(") {\n");
                if (platform) source.append(upcast == null ? "        long self = super.native_getAddressLong();\n" : "        native_getAddressLong();\n");
                source.append(indent(platform ? JavaApiSource.trace(recipe, method) + body : JavaApiSource.STUB, 8)).append("    }\n\n");
            } else if (method.kind() == Kind.DESTROY) {
                if (platform) {
                    source.append("    @Override protected void deleteNative(long address) {\n        ")
                            .append(recipe.bindingClass()).append(".").append(method.hook()).append("(address);\n    }\n\n");
                }
                source.append("    @Override public void dispose() { super.dispose(); }\n")
                        .append("    public void close() { dispose(); }\n");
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
        source.append("    ").append(access).append(owner).append("(long self, boolean ownsMemory) { super(")
                .append(address).append(", ownsMemory);").append(assign).append(" }\n\n");
        if (upcast == null) {
            source.append("    protected final String native_target() { return ").append(recipe.bindingClass()).append(".native_target(); }\n\n");
        } else {
            source.append("    @Override public long native_getAddressLong() { super.native_getAddressLong(); return self; }\n\n");
        }
        if (recipe.isBase(owner)) {
            source.append("    ").append(access).append("final long native_getAddressAs").append(owner).append("(String target) { ")
                    .append(upcast == null ? "native_getAddressLong(target); return super.native_getAddressLong();" : "native_getAddressLong(target); return self;").append(" }\n\n");
        }
    }

    private static void appendOwnership(StringBuilder source, String owner, boolean platform) {
        for (var method : List.of("void native_releaseOwnership() { super.native_releaseOwnership(); }",
                "void native_takeOwnership() { super.native_takeOwnership(); }",
                "void native_reset() { super.native_reset(); }",
                "void native_copy(" + owner + " other) { super.native_copy(other); }")) {
            source.append("    public ").append(platform ? method : method.substring(0, method.indexOf('{')) + "{ " + JavaApiSource.STUB.strip() + " }").append("\n");
        }
    }

    private static void appendCleanup(StringBuilder source, Recipe recipe, List<Operation> listeners) {
        source.append("    protected void checkListeners() {\n");
        source.append("        super.checkListeners();\n");
        appendChecks(source, recipe, listeners);
        source.append("    }\n\n    protected void detachListeners() {\n");
        appendDetach(source, listeners);
        source.append("        super.detachListeners();\n");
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
