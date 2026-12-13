package com.github.xpenatan.jparser.generator.verification;

import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.xpenatan.jparser.model.Recipe;
import com.github.xpenatan.jparser.model.Recipe.Operation;
import java.nio.file.Path;
import java.util.Locale;

abstract class TargetBindings {
    final String name;
    final String hookSuffix;

    TargetBindings(String name, String hookSuffix) {
        this.name = name;
        this.hookSuffix = hookSuffix;
    }

    static TargetBindings forName(String name) {
        return switch (name) {
            case "JNI" -> new JniBindings();
            case "FFM" -> new FfmBindings();
            case "TEAVM" -> new WebBindings();
            case "JNATIVE" -> new JNativeBindings();
            default -> throw new IllegalArgumentException(name);
        };
    }

    abstract boolean matches(GeneratedBindings bindings, Operation operation, MethodDeclaration method, String body);

    Path bridgeFile(Recipe recipe, Path root) {
        return root.resolve("cpp/" + recipe.library() + "_" + name.toLowerCase(Locale.ROOT) + ".cpp");
    }

    int firstWireParameter() {
        return 0;
    }

    String wireType(String javaType) {
        return javaType;
    }

    void verifyHelper(GeneratedBindings bindings, MethodDeclaration method, String nativeBody) {
    }

}
