package com.github.xpenatan.jparser.builder.tool;

import com.github.xpenatan.jparser.model.Recipe;
import java.lang.invoke.MethodType;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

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
        long owners = model.operations().stream().filter(op -> op.kind() == Recipe.Kind.CREATE).map(Recipe.Operation::owner).distinct().count();
        for (var callback : model.callbacks()) {
            String signature = callback.parameters().stream().map(Recipe.Param::descriptor)
                    .collect(Collectors.joining("", "(", ")" + (callback.resultRef() == null ? callback.result().descriptor : callback.resultRef().descriptor())));
            check(callback.name(), "invoke", signature);
        }
        for (var op : model.operations()) {
            if (!op.exposed()) continue;
            String signature = op.descriptor().replace("LIntListener;", "L" + prefix + "IntListener;");
            switch (op.kind()) {
                case CREATE -> check(model.facade(), owners > 1 ? "create" + op.owner() : "create",
                        signature.substring(0, signature.indexOf(')') + 1) + "L" + prefix + op.owner() + ";");
                case STATIC -> check(model.facade(), op.name(), signature);
                case INSTANCE -> check(op.owner(), op.name(), signature);
                case DESTROY -> check(op.owner(), "close", "()V");
            }
        }
    }

    private void check(String owner, String name, String descriptor) {
        String type = model.javaPackage() + "." + owner;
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
