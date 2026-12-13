package com.github.xpenatan.jparser.model;

import com.github.xpenatan.jparser.model.Recipe.Block;
import com.github.xpenatan.jparser.model.Recipe.Kind;
import com.github.xpenatan.jparser.model.Recipe.Param;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.stream.Collectors;

final class BindingDeclarations {
    record Method(BindingDeclaration declaration, List<Block> blocks, boolean exposed) {}

    private record Signature(String owner, String name, List<NativeType> types) {
        static Signature of(String owner, String name, List<Param> parameters) {
            return new Signature(owner, name, parameters.stream().map(Param::type).toList());
        }

    }

    private BindingDeclarations() {
    }

    static List<Method> merge(List<BindingDeclaration> idl, List<BaseReader.Method> baseMethods) {
        var declarations = new ArrayList<>(idl);
        var bySignature = new HashMap<Signature, BindingDeclaration>();
        for (var declaration : idl) {
            bySignature.putIfAbsent(Signature.of(declaration.owner(), declaration.name(), declaration.params()), declaration);
        }
        var javaHooks = baseMethods.stream().map(m -> Signature.of(m.owner(), m.hook(), m.params())).collect(Collectors.toSet());
        var overrides = new HashMap<String, List<Block>>();
        var privateHelpers = new HashSet<String>();
        for (var base : baseMethods) {
            Signature signature = Signature.of(base.owner(), base.name(), base.params());
            if (!base.name().equals(base.hook()) && javaHooks.contains(signature)) {
                // Keep the native helper distinct when a Java wrapper owns the public name.
                signature = new Signature(base.owner(), base.hook(), signature.types());
            }
            BindingDeclaration declaration = bySignature.get(signature);
            if (declaration == null) {
                declaration = new BindingDeclaration(base.owner(), signature.name(), Kind.STATIC, base.result(), base.params(),
                        base.source(), base.line(), null, false);
                bySignature.put(signature, declaration);
                declarations.add(declaration);
                if (!base.exposed()) {
                    privateHelpers.add(declaration.key());
                }
            }
            if (declaration.result() != base.result()) {
                throw new IllegalArgumentException(base.source() + ":" + base.line() + ": incompatible return for " + base.name());
            }
            if (overrides.put(declaration.key(), base.blocks()) != null) {
                throw new IllegalArgumentException("Duplicate base hook " + declaration.key());
            }
        }
        return declarations.stream().map(d ->
                new Method(d, overrides.getOrDefault(d.key(), List.of()), !privateHelpers.contains(d.key()))).toList();
    }

}
