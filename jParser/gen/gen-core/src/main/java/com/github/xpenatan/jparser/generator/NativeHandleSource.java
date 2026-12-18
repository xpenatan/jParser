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

    static void writeHandle(Recipe recipe, String owner, Path directory, boolean platform) throws IOException {
        var methods = recipe.forOwner(owner).stream().flatMap(op -> op.publicForms().stream()).toList();
        var upcast = recipe.upcast(owner);
        boolean base = recipe.isBase(owner);
        boolean owned = methods.stream().anyMatch(op -> op.kind() == Kind.CREATE);
        if (!base && !owned && methods.stream().noneMatch(op -> op.kind() == Kind.INSTANCE)) {
            return;
        }
        var source = new StringBuilder(JavaApiSource.apiPackage(recipe, platform)).append(base ? "public class " : "public final class ").append(owner);
        if (upcast != null) source.append(" extends ").append(upcast.member().name());
        if (platform && upcast == null) source.append(" implements ").append(recipe.lifetimeName()).append(owned ? ", AutoCloseable" : "");
        else if (owned) source.append(" implements AutoCloseable");
        source.append(" {\n");
        var listeners = methods.stream().filter(Operation::registersListener).toList();
        if (platform) {
            appendHandle(source, recipe, owner, upcast);
            if (base || upcast != null) appendCleanup(source, recipe, listeners, upcast);
            for (var listener : listeners) source.append("    private long __jp").append(listener.hook()).append(";\n\n");
        } else {
            source.append(base ? "    " : "    private ").append(owner).append("() {}\n")
                    .append("    public boolean jParserAlive() { ").append(JavaApiSource.STUB.strip()).append(" }\n")
                    .append("    public long jParserHandle(String target) { ").append(JavaApiSource.STUB.strip()).append(" }\n\n");
        }
        for (var method : methods) {
            if (!method.exposed()) {
                continue;
            }
            if (method.kind() == Kind.INSTANCE) {
                String body = method.registersListener() ? ListenerSupport.setter(recipe, method) : ByteTransfers.publicBody(recipe, method, owner);
                source.append("    public ").append(method.javaResult()).append(" ").append(method.name()).append("(")
                        .append(params(method.parameters())).append(") {\n");
                if (platform) source.append("        if (!jParserAlive()) throw new IllegalStateException(\"").append(owner).append(" is closed\");\n");
                source.append(indent(platform ? body : JavaApiSource.STUB, 8)).append("    }\n\n");
            } else if (method.kind() == Kind.DESTROY) {
                if (platform) appendClose(source, recipe, method, listeners, base || upcast != null);
                else source.append("    @Override\n    public void close() { ").append(JavaApiSource.STUB.strip()).append(" }\n");
                source.append("    public void dispose() { close(); }\n");
            }
        }
        write(javaFile(directory, recipe, owner), source.append("}\n").toString());
    }

    private static void appendHandle(StringBuilder source, Recipe recipe, String owner, Operation upcast) {
        boolean root = upcast == null;
        source.append(root ? "    private long self;\n" : "    private final long self;\n");
        if (root) source.append("    final ").append(recipe.lifetimeName()).append(" parent;\n");
        source.append("\n    ").append(owner).append("(long self) { this(self, null); }\n\n    ").append(owner)
                .append("(long self, ").append(recipe.lifetimeName()).append(" parent) {\n");
        if (root) {
            source.append("        if (self == 0) throw new IllegalStateException(\"Native creation failed for ").append(owner)
                    .append("\");\n        this.parent = parent;\n");
        } else {
            source.append("        super(").append(recipe.bindingClass()).append(".").append(upcast.hook()).append("(self), parent);\n");
        }
        source.append("        this.self = self;\n    }\n\n");
        if (root) {
            source.append("    public boolean jParserAlive() { return self != 0 && (parent == null || parent.jParserAlive()); }\n\n")
                    .append("    final void jParserInvalidate() { self = 0; }\n\n")
                    .append("    final void jParserCheckTarget(String target) {\n")
                    .append("        if (!jParserAlive()) throw new IllegalStateException(\"Closed native handle\");\n")
                    .append("        if (!").append(recipe.bindingClass()).append(".jParserTarget().equals(target)) throw new IllegalArgumentException(\"Incompatible native binding target\");\n    }\n\n");
        }
        source.append("    public long jParserHandle(String target) { jParserCheckTarget(target); return self; }\n\n");
        if (recipe.isBase(owner)) {
            source.append("    final long jParserHandleAs").append(owner)
                    .append("(String target) { jParserCheckTarget(target); return self; }\n\n");
        }
    }

    // The root stores liveness. Every layer keeps the C++ address appropriate for its own calls.
    private static void appendCleanup(StringBuilder source, Recipe recipe, List<Operation> listeners, Operation upcast) {
        source.append("    void jParserCheckListeners() {\n");
        if (upcast != null) source.append("        super.jParserCheckListeners();\n");
        appendChecks(source, recipe, listeners);
        source.append("    }\n\n    void jParserDetachListeners() {\n");
        appendDetach(source, listeners);
        if (upcast != null) source.append("        super.jParserDetachListeners();\n");
        source.append("    }\n\n");
    }

    private static void appendClose(StringBuilder source, Recipe recipe, Operation method, List<Operation> listeners, boolean hierarchy) {
        source.append("    @Override\n    public void close() {\n")
                .append("        if (!jParserAlive()) return;\n")
                .append("        if (parent != null) { jParserInvalidate(); return; }\n")
                .append("        long handle = self;\n");
        if (hierarchy) {
            source.append("        jParserCheckListeners();\n        jParserDetachListeners();\n");
        } else {
            if (listeners.size() > 1) appendChecks(source, recipe, listeners);
            appendDetach(source, listeners);
        }
        source.append("        jParserInvalidate();\n        ").append(recipe.bindingClass()).append(".").append(method.hook()).append("(handle);\n    }\n\n");
    }

    private static void appendChecks(StringBuilder source, Recipe recipe, List<Operation> listeners) {
        for (var listener : listeners) {
            String slot = "__jp" + listener.hook();
            source.append("        if (").append(slot).append(" != 0 && ").append(recipe.bindingClass()).append(".listenerCurrent(").append(slot)
                    .append(") != 0) throw new IllegalStateException(\"Cannot close an active callback owner\");\n");
        }
    }

    private static void appendDetach(StringBuilder source, List<Operation> listeners) {
        for (var listener : listeners) {
            source.append("        if (__jp").append(listener.hook()).append(" != 0) ").append(listener.name()).append("(null);\n");
        }
    }
}
