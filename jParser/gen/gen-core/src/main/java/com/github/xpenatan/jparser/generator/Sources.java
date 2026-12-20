package com.github.xpenatan.jparser.generator;

import com.github.xpenatan.jparser.model.*;
import com.github.javaparser.StaticJavaParser;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.expr.MethodCallExpr;
import static com.github.xpenatan.jparser.model.Recipe.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.List;
import java.util.stream.Collectors;

public final class Sources {
    public static void write(Path path, String content) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, content.replace("\r\n", "\n"));
    }

    public static Path javaFile(Path sourceRoot, Recipe r, String name) {
        return sourceRoot.resolve(r.javaPackage().replace('.', '/')).resolve(name + ".java");
    }

    public static Path bindingFile(Path directory, Recipe recipe) {
        return directory.resolve(recipe.bindingPackage().replace('.', '/')).resolve(recipe.bindingClass() + ".java");
    }

    public static String bindingPackageLine(Recipe recipe) {
        return "package " + recipe.bindingPackage() + ";\n\nimport " + recipe.javaPackage() + ".*;\n";
    }

    /** Each platform supplies the public API classes and its existing launcher entry point. */
    public static void writePlatformApi(Recipe recipe, Path directory, String suffix) throws IOException {
        JavaApiSource.writePlatform(recipe, directory, suffix.equals("Ffm"));
        String entry = recipe.prefix() + suffix;
        String open = suffix.equals("Web")
                ? "    public static void open(java.util.function.Consumer<" + recipe.facade() + "> ready, java.util.function.Consumer<String> error) {\n"
                    + "        " + recipe.bindingType() + ".open(ready, error);\n"
                : "    public static " + recipe.facade() + " open() {\n        return new " + recipe.facade() + "();\n";
        write(javaFile(directory, recipe, entry), packageLine(recipe) + "public final class " + entry + " {\n    private " + entry + "() {}\n\n" + open + "    }\n}\n");
    }

    public static String packageLine(Recipe r) {
        return "package " + r.javaPackage() + ";\n\n";
    }

    public static String params(List<Param> parameters) {
        return parameters.stream().map(p -> p.javaType() + " " + p.name()).collect(Collectors.joining(", "));
    }

    public static String args(List<Param> parameters) {
        return parameters.stream().map(Param::name).collect(Collectors.joining(", "));
    }

    public static String indent(String body, int spaces) {
        return body.indent(spaces);
    }

    public static String heading(String target, String command, String body) {
        return "    /*[-" + target + ";-" + command + "]\n" + indent(body.replace("*/", "*&#47;"), 8) + "    */\n";
    }

    public static String literal(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r") + "\"";
    }

    public static String returned(NativeType result, String expression) {
        return (result == NativeType.VOID ? "" : "return ") + expression + ";";
    }

    public static boolean mapped(Operation op) {
        return op.exportsSymbol();
    }

    public static String prototype(Operation op, String symbol) {
        return op.wireResult().c + " " + symbol + "(" + op.cParams() + ")";
    }

    public static String ffmPrototype(Recipe recipe, Operation op) {
        var policy = recipe.ffmCall(op);
        var symbol = recipe.ffmSymbol(op);
        if (policy == null || !policy.transfer()) return prototype(op, symbol);
        var args = new java.util.ArrayList<String>();
        for (var p : op.wireParameters()) {
            if (policy.direct().contains(p.name())) {
                args.add("uint8_t* " + p.name());
                args.add("int32_t " + p.name() + "_size");
            } else args.add((policy.strings().contains(p.name()) ? "const char*" : p.type().c) + " " + p.name());
        }
        return (policy.maxBytes() > 0 ? "const char*" : op.wireResult().c) + " " + symbol + "("
                + (args.isEmpty() ? "void" : String.join(", ", args)) + ")";
    }

    public static String bridge(Operation op, String target) {
        return "jp_" + target.toLowerCase(java.util.Locale.ROOT) + "_" + op.symbol();
    }

    public static void requireImplementation(Operation op, String target) {
        if (!mapped(op) && !hasNativeBody(op, target) && replacement(op, target) == null) {
            throw new IllegalArgumentException(op.source() + ":" + op.line() + ": " + target + " has no binding for " + op.key());
        }
    }

    private static boolean hasNativeBody(Operation op, String target) {
        return op.compiledBody() != null || (target.equals("TEAVM") && op.webBody() != null)
                || op.block(target, "NATIVE") != null;
    }

    public static Block replacement(Operation op, String target) {
        var block = op.block(target, "REPLACE_BLOCK");
        if (block == null) block = op.block(target, "REPLACE");
        if (block == null && !hasNativeBody(op, target)) block = op.block("JAVA","REPLACE_BLOCK");
        return block;
    }

    public static String javaOverride(Recipe r, Operation op, String target) {
        var b = replacement(op, target);
        if (b == null) return null;
        boolean complete = b.command().equals("REPLACE");
        MethodDeclaration method = StaticJavaParser.parseMethodDeclaration(complete ? b.body() :
                "public " + op.wireResult().java + " " + op.hook() + "(" + params(op.wireParameters()) + ") " + b.body());
        if (op.exposed() && (!method.getTypeAsString().equals(op.wireResult().java)
                || !method.getParameters().stream().map(p -> p.getTypeAsString()).toList().equals(
                        op.wireParameters().stream().map(Param::javaType).toList()))) {
            throw new IllegalArgumentException(b.source()+":"+b.line()+": "+target+" replacement changes the signature of "+op.key());
        }
        method.setName(op.hook());
        method.setStatic(true);
        if (op.exposed()) method.setPublic(true);
        var helpers = r.forOwner(op.owner());
        for (var call : method.findAll(MethodCallExpr.class)) {
            if (call.getScope().isPresent() && !call.getScope().get().isThisExpr()) continue;
            if (call.getScope().isPresent()) call.removeScope();
            String local = call.getNameAsString();
            var helper = helpers.stream().filter(h -> h.name().equals(local)).findFirst();
            if (helper.isEmpty() && local.startsWith("internal_native_")) {
                String alias = local.substring("internal_native_".length());
                helper = helpers.stream().filter(h -> h.name().equals(alias)).findFirst();
            }
            helper.ifPresent(h -> call.setName(h.hook()));
        }
        String declaration = method.toString();
        String body = complete ? declaration : method.getBody().orElseThrow().toString();
        return heading(target, b.command(), body) + indent(declaration, 4) + "\n";
    }

    public static String additions(Operation op, String target) {
        return op.blocks().stream().filter(b -> b.target().equals(target) && b.command().startsWith("ADD"))
                .map(b -> indent(b.body(), 4) + "\n").collect(Collectors.joining());
    }

    private Sources() {}
}
