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
        var methods = recipe.forOwner(owner);
        boolean owned = methods.stream().anyMatch(op -> op.kind() == Kind.CREATE);
        if (!owned && methods.stream().noneMatch(op -> op.kind() == Kind.INSTANCE)) {
            return;
        }
        var source = new StringBuilder(JavaApiSource.apiPackage(recipe, platform)).append("public final class ").append(owner);
        if (platform) source.append(" implements ").append(recipe.lifetimeName()).append(owned ? ", AutoCloseable" : "");
        else if (owned) source.append(" implements AutoCloseable");
        source.append(" {\n");
        var listeners = methods.stream().filter(Operation::registersListener).toList();
        if (platform) {
            appendHandle(source, recipe, owner);
            for (var listener : listeners) source.append("    private long __jp").append(listener.hook()).append(";\n\n");
        } else {
            source.append("    private ").append(owner).append("() {}\n")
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
                if (platform) appendClose(source, recipe, method, listeners);
                else source.append("    @Override\n    public void close() { ").append(JavaApiSource.STUB.strip()).append(" }\n");
            }
        }
        write(javaFile(directory, recipe, owner), source.append("}\n").toString());
    }

    private static void appendHandle(StringBuilder source, Recipe recipe, String owner) {
        source.append("    private long self;\n    private final ").append(recipe.lifetimeName()).append(" parent;\n\n    ").append(owner)
                .append("(long self) { this(self, null); }\n\n    ").append(owner).append("(long self, ").append(recipe.lifetimeName()).append(" parent) {\n")
                .append("        if (self == 0) throw new IllegalStateException(\"Native creation failed for ").append(owner)
                .append("\");\n        this.self = self;\n        this.parent = parent;\n    }\n\n")
                .append("    public boolean jParserAlive() { return self != 0 && (parent == null || parent.jParserAlive()); }\n\n")
                .append("    public long jParserHandle(String target) {\n        if (!jParserAlive()) throw new IllegalStateException(\"Closed native handle\");\n")
                .append("        if (!").append(recipe.bindingClass()).append(".jParserTarget().equals(target)) throw new IllegalArgumentException(\"Incompatible native binding target\");\n        return self;\n    }\n\n");
    }

    private static void appendClose(StringBuilder source, Recipe recipe, Operation method, List<Operation> listeners) {
        source.append("    @Override\n    public void close() {\n")
                .append("        long handle = self;\n        if (handle == 0) return;\n")
                .append("        if (parent != null) { self = 0; return; }\n");
        if (listeners.size() > 1) {
            for (var listener : listeners) {
                String slot = "__jp" + listener.hook();
                source.append("        if (").append(slot).append(" != 0 && ").append(recipe.bindingClass()).append(".listenerCurrent(").append(slot)
                        .append(") != 0) throw new IllegalStateException(\"Cannot close an active callback owner\");\n");
            }
        }
        for (var listener : listeners) {
            source.append("        if (__jp").append(listener.hook()).append(" != 0) ").append(listener.name()).append("(null);\n");
        }
        source.append("        self = 0;\n        ").append(recipe.bindingClass()).append(".").append(method.hook()).append("(handle);\n    }\n\n");
    }

}
