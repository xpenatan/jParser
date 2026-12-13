package com.github.xpenatan.jparser.generator;

import com.github.xpenatan.jparser.generator.verification.GeneratedBindings;
import com.github.xpenatan.jparser.model.Recipe;
import java.io.IOException;
import java.nio.file.Path;

public final class BindingVerifier {
    private BindingVerifier() {
    }

    public static void verify(Recipe recipe, String target, Path root, Path abiHeader) throws IOException {
        var bindings = GeneratedBindings.read(recipe, target, root, abiHeader);
        for (var operation : recipe.targetOperations()) {
            if (operation.block(target, "REMOVE") == null) {
                bindings.verifyOperation(operation);
            }
        }
        bindings.verifyHelpers();
    }

}
