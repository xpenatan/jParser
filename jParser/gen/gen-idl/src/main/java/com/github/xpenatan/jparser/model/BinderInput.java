package com.github.xpenatan.jparser.model;

import com.github.xpenatan.jparser.idl.IdlParser;
import com.github.xpenatan.jparser.idl.model.IdlFile;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** The single WebIDL file for Emscripten and the C++ names used by its glue. */
public record BinderInput(String idl, String cppAliases) {
    static BinderInput merge(IdlFile source, Map<String, String> sdkTypes) throws IOException {
        if (sdkTypes.isEmpty()) return new BinderInput(source.text(), "");
        var idl = new StringBuilder(source.text());
        var cpp = new StringBuilder();
        var sdk = IdlParser.parse("NativeTypes.idl", resource("NativeTypes.idl"));
        int included = 0;
        for (var declaration : sdk.classes()) {
            String name = declaration.name();
            if (!sdkTypes.containsKey(name)) continue;
            idl.append("\n\n").append(sdk.textOf(declaration));
            cpp.append("using jparser::").append(name).append(";\n");
            included++;
        }
        for (var entry : new java.util.TreeMap<>(sdkTypes).entrySet()) {
            String element = entry.getValue();
            if (element.isEmpty()) continue;
            String name = entry.getKey();
            var objects = IdlParser.parse(name + ".idl", resource("NativeObjects.idl.in")
                    .replace("NativeObjects", name).replace("@ELEMENT@", element));
            idl.append("\n\n").append(objects.textOf(objects.classes().get(0)));
            cpp.append("using ").append(name).append(" = jparser::NativeObjects<").append(element).append(">;\n");
            included++;
        }
        if (included != sdkTypes.size()) throw new IOException("Incomplete SDK transfer declarations");
        return new BinderInput(idl.append('\n').toString(), cpp.toString());
    }

    private static String resource(String name) throws IOException {
        try (var resource = BinderInput.class.getResourceAsStream(name)) {
            if (resource == null) throw new IOException("Missing SDK resource " + name);
            return new String(resource.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
