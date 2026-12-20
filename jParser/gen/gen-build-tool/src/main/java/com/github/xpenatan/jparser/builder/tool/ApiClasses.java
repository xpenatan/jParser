package com.github.xpenatan.jparser.builder.tool;

import com.github.xpenatan.jparser.model.Recipe;
import com.github.xpenatan.jparser.model.BufferBinding;
import java.lang.invoke.MethodType;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Checks bytecode signatures without initializing game classes. */
public final class ApiClasses {
    private final Recipe model;
    private final ClassLoader loader;
    private final Map<String, Set<String>> signatures = new HashMap<>();

    private ApiClasses(Recipe model, ClassLoader loader) {
        this.model = model;
        this.loader = loader;
    }

    public static void verify(Recipe model, ClassLoader loader) {
        new ApiClasses(model, loader).verifyMethods();
    }

    private void verifyMethods() {
        String prefix = model.javaPackage().replace('.', '/') + "/";
        if (model.schema() >= 8) check(model.facade(), "memory", "()Lcom/github/xpenatan/jparser/api/NativeMemory;");
        long owners = model.operations().stream().filter(op -> op.kind() == Recipe.Kind.CREATE).map(Recipe.Operation::owner).distinct().count();
        for (var callback : model.callbacks()) {
            for (var method : callback.methods()) check(callback.name(), model.callbackMethodName(method), method.descriptor());
        }
        for (var op : model.operations().stream().flatMap(method -> method.publicForms().stream()).toList()) {
            if (!op.exposed()) continue;
            String signature = op.descriptor().replace("LIntListener;", "L" + prefix + "IntListener;");
            var buffer = BufferBinding.of(op);
            if (buffer != null) {
                String view = "Lcom/github/xpenatan/jparser/api/NativeBuffer;";
                if (buffer.producer()) check(op.owner(), op.name() + "Buffer", "()" + view);
                else {
                    StringBuilder params = new StringBuilder("(");
                    for (var p : op.parameters()) if (!p.name().equals(buffer.length()))
                        params.append(p.name().equals(buffer.pointer()) ? view : p.descriptor());
                    check(op.kind() == Recipe.Kind.STATIC ? model.facade() : op.owner(), op.name(),
                            params + signature.substring(signature.indexOf(')')));
                }
            }
            switch (op.kind()) {
                case CREATE -> check(model.facade(), owners > 1 ? "create" + op.owner() : "create",
                        signature.substring(0, signature.indexOf(')') + 1) + "L" + model.ownerPackage(op.owner()).replace('.', '/') + "/" + op.owner() + ";");
                case STATIC -> check(model.facade(), op.name(), signature);
                case INSTANCE -> check(op.owner(), op.name(), signature);
                case DESTROY -> check(op.owner(), "close", "()V");
            }
        }
    }

    private void check(String owner, String name, String descriptor) {
        String type = model.ownerPackage(owner) + "." + owner;
        var methods = signatures.computeIfAbsent(type, key -> {
            try {
                var members = new HashSet<String>();
                for (var method : Class.forName(key, false, loader).getDeclaredMethods()) {
                    members.add(method.getName() + MethodType.methodType(method.getReturnType(), method.getParameterTypes()).descriptorString());
                }
                return members;
            } catch (ClassNotFoundException missing) { throw new IllegalArgumentException("Missing Java API class " + key, missing); }
        });
        if (!methods.contains(name + descriptor)) throw new IllegalArgumentException("Java API mismatch for " + model.library() + ": " + type + "." + name + descriptor);
    }
}
