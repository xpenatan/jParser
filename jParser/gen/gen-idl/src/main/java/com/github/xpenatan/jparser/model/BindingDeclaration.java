package com.github.xpenatan.jparser.model;

import java.util.List;

/** An operation before base Java overrides, native symbols and ABI validation. */
record BindingDeclaration(String owner, String name, Recipe.Kind kind, NativeType result, List<Recipe.Param> params,
                          String source, int line, Recipe.Ref reference, boolean status, Recipe.Member member) {
    BindingDeclaration(String owner, String name, Recipe.Kind kind, NativeType result, List<Recipe.Param> params,
                       String source, int line, Recipe.Ref reference, boolean status) {
        this(owner, name, kind, result, params, source, line, reference, status, null);
    }

    String key() {
        return owner + "." + name + Recipe.methodDescriptor(params, result, reference);
    }
}
