package com.github.xpenatan.jparser.web;

import com.github.xpenatan.jparser.model.Recipe;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.stream.Collectors;

import static com.github.xpenatan.jparser.generator.Sources.literal;
import static com.github.xpenatan.jparser.generator.Sources.write;

final class WebModuleLoader {
    private static final String TEMPLATE = "/com/github/xpenatan/jparser/loader/web/module-loader.js.in";

    private WebModuleLoader() {
    }

    static void writeLoader(Recipe recipe, Path assets) throws IOException {
        writeLoader(recipe, assets, false);
    }

    static void writeJavaScript(Recipe recipe, Path assets) throws IOException {
        writeLoader(recipe, assets, true);
    }

    private static void writeLoader(Recipe recipe, Path assets, boolean javascript) throws IOException {
        String dependencies = recipe.dependencies().stream()
                .map(dep -> "[" + literal(dep.library()) + ", " + literal(dep.abi()) + "]")
                .collect(Collectors.joining(", "));
        try (var input = WebModuleLoader.class.getResourceAsStream(TEMPLATE)) {
            if (input == null) {
                throw new IOException("Missing web loader template " + TEMPLATE);
            }
            String template = new String(input.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
            String script = template.formatted(literal(recipe.library()), literal("jp_" + recipe.library()),
                    dependencies, literal(recipe.webHost()), recipe.abiMajor(), literal("_" + recipe.fingerprintSymbol()),
                    literal(recipe.abiFingerprint()), javascript ? WebJavaScriptAbi.adapter(recipe) : "null");
            write(assets.resolve(recipe.library() + ".loader.js"), script);
        }
    }

}
