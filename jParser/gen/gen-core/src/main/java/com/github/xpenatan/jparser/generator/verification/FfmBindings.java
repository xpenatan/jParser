package com.github.xpenatan.jparser.generator.verification;

import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.xpenatan.jparser.model.Recipe.Block;
import com.github.xpenatan.jparser.model.Recipe.Operation;
import java.util.Set;
import java.util.regex.Pattern;

import static com.github.xpenatan.jparser.generator.Sources.literal;
import static com.github.xpenatan.jparser.generator.Sources.ffmPrototype;

final class FfmBindings extends TargetBindings {
    private static final Set<String> HELPERS = Set.of("checkAbi", "copyBytesIn", "copyBytesOut", "freeBytes",
            "retainListener", "listenerCurrent", "releaseListener");
    private static final Pattern DOWNCALL = Pattern.compile("(call[0-9]+)\\.invokeExact");

    FfmBindings() {
        super("FFM", "");
    }

    @Override
    boolean matches(GeneratedBindings bindings, Operation operation, MethodDeclaration method, String body) {
        String implementation = method.getBody().orElseThrow().toString();
        Block custom = operation.block(name, "NATIVE");
        if (custom != null) {
            var field = DOWNCALL.matcher(implementation);
            if (!field.find() || !bindings.javaSource.contains(" " + field.group(1) + " = bind(" + literal(bindings.recipe.ffmSymbol(operation)) + ",")) {
                return false;
            }
            if (operation.definesFfmExport()) {
                return body.equals(custom.body()) && bindings.nativeSource.contains(body + "\n");
            }
            var expected = ffmPrototype(bindings.recipe, operation) + " {\n    jp_" + bindings.recipe.library()
                    + "_ffm_error(0);\n    try {\n" + body.indent(8) + "    } catch (...) {";
            return body.equals(custom.body()) && bindings.nativeSource.contains(expected);
        }
        String[] parts = body.split("\n", 2);
        if (parts.length != 2) {
            return false;
        }
        var field = DOWNCALL.matcher(parts[1]);
        var policy = bindings.recipe.ffmCall(operation);
        if (parts[0].contains("Linker.Option.critical(false)") != (policy != null && policy.critical())) return false;
        return field.find() && bindings.javaSource.contains(" " + field.group(1) + " = " + parts[0] + ";")
                && compact(implementation).contains(compact(parts[1])) && parts[0].contains(literal(bindings.recipe.ffmSymbol(operation)))
                && bindings.abiHeader.contains(ffmPrototype(bindings.recipe, operation) + ";");
    }

    @Override
    void verifyHelper(GeneratedBindings bindings, MethodDeclaration method, String nativeBody) {
        String name = method.getNameAsString();
        if (HELPERS.contains(name)) {
            String body = bindings.heading(method, name);
            if (!compact(method.getBody().orElseThrow().toString()).contains(compact(body))) {
                throw bindings.failure(name, "FFM helper differs");
            }
        }
    }

    private static String compact(String source) {
        return source.replaceAll("\\s+", "");
    }

}
