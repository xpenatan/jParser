package com.github.xpenatan.jparser.model;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.stream.Collectors;

public final class RecipeIO {
    private static final Gson JSON = new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create();

    public static JsonObject object(Path file) throws IOException {
        return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
    }

    public static String digest(String input) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    public static String fingerprint(int abiMajor, java.util.List<Recipe.Operation> operations, java.util.List<Recipe.Dependency> dependencies) {
        return fingerprint(Recipe.SCHEMA, abiMajor, operations, dependencies);
    }

    static String fingerprint(int schema, int abiMajor, java.util.List<Recipe.Operation> operations, java.util.List<Recipe.Dependency> dependencies) {
        var signatures = new java.util.TreeSet<String>();
        signatures.add("cdecl;int64-handles;fingerprint;thread-local-take-error-v1");
        if (schema >= 8) signatures.add("native-memory-v1");
        dependencies.forEach(dep -> signatures.add("requires:"+dep.library()+":"+dep.abi()+":"+dep.linkage()));
        int query = 0;
        for (var op : operations) {
            var buffer = BufferBinding.of(op);
            if (buffer != null && buffer.producer()) signatures.add("buffer:" + query++ + ":" + op.symbol() + ":" + buffer);
            String args = op.wireParameters().stream().map(p -> p.type().c).collect(Collectors.joining(","));
            String shape = "("+args+")->"+op.wireResult().c;
            if (op.exportsSymbol()) signatures.add(op.symbol()+shape+" "+op.kind()+" "+op.descriptor()+" status="+op.status());
            if (schema >= 7 && op.member() != null) signatures.add("member:" + op.symbol() + ":" + op.member().kind() + ":" + op.member().name());
            if (schema >= 3 && op.block("C", "NATIVE") != null) signatures.add("direct-c-result:" + op.symbol());
            if (op.block("FFM","NATIVE") != null) signatures.add(op.ffmSymbol()+shape);
            if (op.result().usesBytes() || op.parameters().stream().anyMatch(p -> p.type().usesBytes())) signatures.add("owned-byte-vector-v1");
            if (schema >= 5) {
                var refs = java.util.stream.Stream.concat(java.util.stream.Stream.of(op.reference()), op.parameters().stream().map(Recipe.Param::reference));
                refs.filter(java.util.Objects::nonNull).filter(Recipe.Ref::isEnum)
                        .forEach(ref -> signatures.add("enum:" + ref.javaType() + ":" + ref.enumValues()));
                if (op.reference() != null && op.reference().passing() != null) signatures.add("return:" + op.symbol() + ":" + op.reference().passing());
                if (op.reference() != null && op.reference().nullable()) signatures.add("nullable-result:" + op.symbol());
                for (int i = 0; i < op.parameters().size(); i++) {
                    var param = op.parameters().get(i);
                    if (schema >= 7 && param.callback() != null) {
                        var cb = param.callback();
                        for (int j = 0; j < cb.methods().size(); j++) {
                            var method = cb.methods().get(j);
                            signatures.add("callback:" + cb.javaName() + ":" + j + ":" + method.name() + method.descriptor());
                        }
                    }
                    if (schema >= 7 && param.count() != null) signatures.add("count:" + op.symbol() + ":" + i + ":" + param.count());
                    if (param.scoped()) signatures.add("scoped-callback:" + op.symbol() + ":" + i);
                    if (param.reference() != null && param.reference().passing() != null) signatures.add("param:" + op.symbol() + ":" + i + ":" + param.reference().passing());
                    if (param.reference() != null && param.reference().nullable()) signatures.add("nullable-param:" + op.symbol() + ":" + i);
                }
            }
            if (op.takesListener()) signatures.add("int32-listener-v1:uint64-context,int32-value->int32-status");
        }
        return digest("c:" + abiMajor + "\n" + String.join("\n",signatures));
    }

    public static void write(Path file, Recipe recipe) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, JSON.toJson(recipe) + "\n");
    }

    public static Recipe read(Path file) throws IOException {
        try (Reader input = Files.newBufferedReader(file)) {
            return read(input, file.toString());
        }
    }

    public static Recipe read(Reader input, String source) {
        JsonObject json = JsonParser.parseReader(input).getAsJsonObject();
        int schema = json.has("schema") ? json.get("schema").getAsInt() : 0;
        if (schema < 1 || schema > Recipe.SCHEMA) {
            throw new IllegalArgumentException("Unsupported jParser recipe schema in " + source);
        }
        if (schema < 7) upgradeCallbacks(json);
        Recipe value = JSON.fromJson(json, Recipe.class);
        if (schema >= 4) {
            validateIncludes(value.cIncludes(), source);
            validateIncludes(value.cppIncludes(), source);
        }
        Recipe.identifier(value.library(),source);
        Recipe.identifier(value.facade(),source);
        if (!javax.lang.model.SourceVersion.isName(value.javaPackage()) || value.abiMajor()<1 || value.operations().isEmpty())
            throw new IllegalArgumentException("Invalid recipe identity in "+source);
        var symbols = new java.util.HashSet<String>();
        for (var op : value.operations()) {
            Recipe.identifier(op.owner(),source);
            Recipe.identifier(op.name(),source);
            Recipe.identifier(op.symbol(),source);
            if (op.bindingName() != null) Recipe.identifier(op.bindingName(), source);
            if (!symbols.add(op.symbol())) throw new IllegalArgumentException("Duplicate symbol in "+source+": "+op.symbol());
            for (var b : op.blocks()) if (!digest(b.body()).equals(b.sha256()))
                throw new IllegalArgumentException(source+": binding digest mismatch for "+op.key()+"/"+b.target()+"/"+b.command());
        }
        var expected = fingerprint(schema, value.abiMajor(), value.operations(), value.dependencies());
        if (value.settings() != null) expected = value.settings().fingerprint(expected);
        if (!expected.equals(value.abiFingerprint())) {
            throw new IllegalArgumentException("Native ABI fingerprint mismatch for " + value.library() + " in " + source);
        }
        return value;
    }

    private static void upgradeCallbacks(JsonObject json) {
        // Before named callbacks, the signature for invoke was stored directly on the callback.
        for (var op : json.getAsJsonArray("operations")) {
            for (var arg : op.getAsJsonObject().getAsJsonArray("parameters")) {
                var callback = arg.getAsJsonObject().getAsJsonObject("callback");
                if (callback == null || callback.has("methods")) continue;
                var method = new JsonObject();
                method.addProperty("name", "invoke");
                method.addProperty("idlResult", "");
                method.add("result", callback.remove("result"));
                if (callback.has("resultRef")) method.add("resultRef", callback.remove("resultRef"));
                var parameters = callback.remove("parameters").getAsJsonArray();
                method.add("parameters", parameters);
                var empty = new Recipe.CallbackType("", false, "");
                method.add("idlParameters", JSON.toJsonTree(java.util.Collections.nCopies(parameters.size(), empty)));
                String name = callback.get("javaName").getAsString();
                String base = name.substring(name.lastIndexOf('.') + 1);
                callback.addProperty("base", base);
                callback.addProperty("implementation", base + "Impl");
                var methods = new com.google.gson.JsonArray();
                methods.add(method);
                callback.add("methods", methods);
            }
        }
    }

    private static void validateIncludes(java.util.List<String> includes, String source) {
        if (includes == null || includes.isEmpty() ||
                includes.stream().anyMatch(header -> header == null || !Recipe.INCLUDE_OPERAND.matcher(header).matches())) {
            throw new IllegalArgumentException("Invalid native header list in " + source);
        }
    }

    private RecipeIO() {}
}
