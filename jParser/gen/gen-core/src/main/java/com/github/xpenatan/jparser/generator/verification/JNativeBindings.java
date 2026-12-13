package com.github.xpenatan.jparser.generator.verification;

import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.xpenatan.jparser.model.Recipe;
import com.github.xpenatan.jparser.model.Recipe.Operation;
import java.nio.file.Path;

import static com.github.xpenatan.jparser.generator.Sources.prototype;

final class JNativeBindings extends TargetBindings {
    JNativeBindings() {
        super("JNATIVE", "Import");
    }

    @Override
    Path bridgeFile(Recipe recipe, Path root) {
        return root.resolve("native/jp_" + recipe.javaPackage().replace('.', '_') + "_" + recipe.library() + ".h");
    }

    @Override
    boolean matches(GeneratedBindings bindings, Operation operation, MethodDeclaration method, String body) {
        String symbol = importSymbol(method);
        if (symbol.equals(operation.symbol())) {
            return body.equals(prototype(operation, symbol) + ";") && bindings.abiHeader.contains(body);
        }
        return bindings.functionHas(symbol, body);
    }

    @Override
    void verifyHelper(GeneratedBindings bindings, MethodDeclaration method, String nativeBody) {
        String name = method.getNameAsString();
        if (method.getAnnotationByName("NativeExport").isPresent()) {
            String body = bindings.heading(method, name);
            if (!bindings.functionHas(bindings.recipe.listenerPrefix() + "notify", body)) {
                throw bindings.failure(name, "callback bridge differs");
            }
        }
        if (nativeBody != null && method.getAnnotationByName("NativeImport").isPresent()) {
            String symbol = importSymbol(method);
            boolean declared = nativeBody.contains(symbol + "(") && bindings.abiHeader.contains(nativeBody);
            if (!declared && !bindings.functionHas(symbol, nativeBody)) {
                throw bindings.failure(name, "native import differs");
            }
        }
    }

    private String importSymbol(MethodDeclaration method) {
        return method.getAnnotationByName("NativeImport").orElseThrow().asSingleMemberAnnotationExpr()
                .getMemberValue().asStringLiteralExpr().asString();
    }

}
