package com.github.xpenatan.jparser.generator.verification;

import com.github.javaparser.StaticJavaParser;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.xpenatan.jparser.model.Recipe;
import com.github.xpenatan.jparser.model.Recipe.Block;
import com.github.xpenatan.jparser.model.Recipe.Operation;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

import static com.github.xpenatan.jparser.generator.Sources.indent;
import static com.github.xpenatan.jparser.generator.Sources.bindingFile;
import static com.github.xpenatan.jparser.generator.Sources.replacement;

public final class GeneratedBindings {
    final Recipe recipe;
    final String className;
    final String javaSource;
    final String abiHeader;
    final String nativeSource;
    private final Path file;
    private final TargetBindings target;
    private final List<MethodDeclaration> methods;

    private GeneratedBindings(Recipe recipe, TargetBindings target, Path root, Path header) throws IOException {
        this.recipe = recipe;
        this.target = target;
        className = recipe.bindingClass();
        file = bindingFile(root.resolve("java"), recipe);
        javaSource = Files.readString(file).replace("\r\n", "\n");
        abiHeader = Files.readString(header);
        Path bridge = target.bridgeFile(recipe, root);
        nativeSource = bridge == null ? "" : Files.readString(bridge);
        methods = StaticJavaParser.parse(javaSource).findAll(MethodDeclaration.class);
    }

    public static GeneratedBindings read(Recipe recipe, String target, Path root, Path header) throws IOException {
        return new GeneratedBindings(recipe, TargetBindings.forName(target), root, header);
    }

    public void verifyOperation(Operation operation) {
        Block override = replacement(operation, target.name);
        String name = operation.hook() + (override == null ? target.hookSuffix : "");
        List<String> parameterTypes = parameterTypes(operation, override);
        int offset = override == null ? target.firstWireParameter() : 0;
        var candidates = methods.stream().filter(m -> m.getNameAsString().equals(name))
                .filter(m -> matchesParameters(m, parameterTypes, offset)).toList();
        if (candidates.size() != 1) {
            throw failure(operation.key(), "expected one method " + name);
        }
        var method = candidates.get(0);
        String expected = override == null ? nativeHeading(method) : target.name + ";-" + override.command();
        if (override == null && target.name.equals("FFM") && operation.block("FFM", "NATIVE") != null) expected = "CPP;-NATIVE";
        String body = heading(method, operation.key(), expected);
        if (override != null) {
            if (!matchesReplacement(method, override, body)) {
                throw failure(operation.key(), "Java replacement differs");
            }
        } else if (!target.matches(this, operation, method, body)) {
            throw failure(operation.key(), "binding differs from " + operation.symbol() + " implementation");
        }
    }

    private List<String> parameterTypes(Operation operation, Block override) {
        if (!operation.exposed() && override != null && override.command().equals("REPLACE")) {
            return StaticJavaParser.parseMethodDeclaration(override.body()).getParameters().stream()
                    .map(parameter -> parameter.getTypeAsString()).toList();
        }
        var call = recipe.ffmCall(operation);
        if (target.name.equals("FFM") && call != null && call.transfer())
            return operation.wireParameters().stream().map(p -> call.direct().contains(p.name()) ? "java.nio.ByteBuffer"
                    : call.strings().contains(p.name()) ? "String" : p.type().java).toList();
        return operation.wireParameters().stream().map(p -> override == null ? target.wireType(p.type().java) : p.type().java).toList();
    }

    private static boolean matchesParameters(MethodDeclaration method, List<String> expected, int offset) {
        if (method.getParameters().size() != expected.size() + offset) {
            return false;
        }
        for (int i = 0; i < expected.size(); i++) {
            if (!method.getParameter(i + offset).getTypeAsString().equals(expected.get(i))) {
                return false;
            }
        }
        return true;
    }

    private static boolean matchesReplacement(MethodDeclaration method, Block override, String body) {
        var declaration = method.clone();
        declaration.removeComment();
        if (override.command().equals("REPLACE_BLOCK")) {
            return declaration.getBody().orElseThrow().equals(StaticJavaParser.parseBlock(body));
        }
        return declaration.equals(StaticJavaParser.parseMethodDeclaration(body));
    }

    public void verifyHelpers() {
        for (var method : methods) {
            String nativeBody = null;
            if (method.isNative()) {
                nativeBody = heading(method, method.getNameAsString());
                if (method.getAnnotationByName("JSBody").isPresent() && !WebBindings.script(method).equals(nativeBody)) {
                    throw failure(method.getNameAsString(), "JSBody differs");
                }
            }
            target.verifyHelper(this, method, nativeBody);
        }
    }

    String heading(MethodDeclaration method, String key) {
        return heading(method, key, nativeHeading(method));
    }

    private String nativeHeading(MethodDeclaration method) {
        return switch (target.name) {
            case "FFM" -> "JAVA;-DOWNCALL";
            case "TEAVM" -> "JS;-NATIVE";
            case "JNATIVE" -> method.getAnnotationByName("NativeImport")
                    .map(a -> a.asSingleMemberAnnotationExpr().getMemberValue().asStringLiteralExpr().asString())
                    .filter(symbol -> abiHeader.contains(" " + symbol + "("))
                    .map(symbol -> "C;-NATIVE").orElse("CPP;-NATIVE");
            default -> "CPP;-NATIVE";
        };
    }

    private String heading(MethodDeclaration method, String key, String expected) {
        int line = method.getBegin().orElseThrow().line;
        int offset = 0;
        for (int i = 1; i < line; i++) {
            offset = javaSource.indexOf('\n', offset) + 1;
        }
        String before = javaSource.substring(0, offset).stripTrailing();
        int begin = before.lastIndexOf("/*");
        if (begin < 0 || !before.startsWith("/*[-" + expected + "]", begin)
                || !before.endsWith("*/") || before.indexOf("*/", begin) != before.length() - 2) {
            throw failure(key, "missing binding immediately above line " + line);
        }
        int start = before.indexOf(']', begin);
        if (start < 0) {
            throw failure(key, "invalid binding heading");
        }
        String payload = before.substring(start + 1, before.length() - 2).replaceFirst("^\n", "").replaceFirst("\n[ ]*$", "");
        return payload.replaceAll("(?m)^        ", "").replace("*&#47;", "*/");
    }

    boolean functionHas(String symbol, String body) {
        var signature = Pattern.compile("\\b" + Pattern.quote(symbol) + "\\s*\\([^;{}]*\\)\\s*\\{").matcher(nativeSource);
        if (!signature.find()) {
            return false;
        }
        String fragment = nativeSource.substring(signature.end()).replace("\r\n", "\n");
        return fragment.startsWith("\n" + indent(body, 4) + "}");
    }

    IllegalArgumentException failure(String operation, String message) {
        return new IllegalArgumentException(file + " [" + target.name + "] " + operation + ": " + message);
    }

}
