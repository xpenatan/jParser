package com.github.xpenatan.jparser.builder;

import com.github.xpenatan.jparser.model.Recipe;
import java.util.List;

/** A generated downcall. The public key is independent of native symbol obfuscation. */
public record FfmMethod(String key, String owner, String name, String javaMethodName, String symbolName,
        String handleName, String returnType, List<Recipe.Param> parameters, Recipe.Kind kind,
        boolean callbackRelated, boolean attributeAccessor, String source, int line) {
    public FfmMethod { parameters = List.copyOf(parameters); }
}
