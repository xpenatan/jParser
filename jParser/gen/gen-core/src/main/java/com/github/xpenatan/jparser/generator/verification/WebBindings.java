package com.github.xpenatan.jparser.generator.verification;

import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.xpenatan.jparser.model.Recipe;
import com.github.xpenatan.jparser.model.Recipe.Operation;
import java.nio.file.Path;

final class WebBindings extends TargetBindings {
    WebBindings() {
        super("TEAVM", "Js");
    }

    @Override
    Path bridgeFile(Recipe recipe, Path root) {
        return null;
    }

    @Override
    int firstWireParameter() {
        return 1;
    }

    @Override
    String wireType(String javaType) {
        return javaType.equals("long") ? "String" : javaType;
    }

    @Override
    boolean matches(GeneratedBindings bindings, Operation operation, MethodDeclaration method, String body) {
        return script(method).equals(body);
    }

    static String script(MethodDeclaration method) {
        var annotation = method.getAnnotationByName("JSBody").orElseThrow().asNormalAnnotationExpr();
        return annotation.getPairs().stream().filter(p -> p.getNameAsString().equals("script"))
                .findFirst().orElseThrow().getValue().asStringLiteralExpr().asString();
    }

}
