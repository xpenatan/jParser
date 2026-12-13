package com.github.xpenatan.jparser.generator;

import com.github.xpenatan.jparser.model.Recipe;
import com.github.xpenatan.jparser.model.RecipeIO;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

public final class CommonGenerator {
    public void generate(Recipe recipe, Path root) throws IOException {
        generate(recipe, root, root.resolve("api/java"));
    }

    public void generate(Recipe recipe, Path root, Path coreSources) throws IOException {
        JavaApiSource.writeApi(recipe, coreSources);
        new CFacade().generate(recipe, root.resolve("abi"));
        Path include = Files.createDirectories(root.resolve("abi/include/jparser"));
        try (var header = CommonGenerator.class.getResourceAsStream("NativeTypes.hpp")) {
            if (header == null) throw new IOException("Missing SDK resource NativeTypes.hpp");
            Files.copy(header, include.resolve("NativeTypes.hpp"), StandardCopyOption.REPLACE_EXISTING);
        }
        RecipeIO.write(root.resolve("recipe/binding.json"), recipe);
    }

}
