package com.github.xpenatan.jparser.generator.verification;

import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.xpenatan.jparser.model.Recipe.Operation;
import java.util.stream.Collectors;

final class JniBindings extends TargetBindings {
    JniBindings() {
        super("JNI", "");
    }

    @Override
    boolean matches(GeneratedBindings bindings, Operation operation, MethodDeclaration method, String body) {
        String signature = operation.wireParameters().stream().map(p -> p.type().descriptor).collect(Collectors.joining());
        String symbol = classSymbol(bindings) + operation.hook().replace("_", "_1") + "__" + signature;
        return bindings.functionHas(symbol, body);
    }

    @Override
    void verifyHelper(GeneratedBindings bindings, MethodDeclaration method, String nativeBody) {
        String name = method.getNameAsString();
        if (nativeBody != null && !name.startsWith("n") && !bindings.functionHas(classSymbol(bindings) + name, nativeBody)) {
            throw bindings.failure(name, "JNI helper differs");
        }
    }

    private String classSymbol(GeneratedBindings bindings) {
        String owner = bindings.recipe.bindingPackage() + "." + bindings.className;
        return "Java_" + owner.replace("_", "_1").replace('.', '_') + "_";
    }

}
