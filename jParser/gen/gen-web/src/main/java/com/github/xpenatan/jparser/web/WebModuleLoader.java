package com.github.xpenatan.jparser.web;

import com.github.xpenatan.jparser.model.Recipe;
import java.io.IOException;
import java.nio.file.Path;
import java.util.stream.Collectors;

import static com.github.xpenatan.jparser.generator.Sources.heading;
import static com.github.xpenatan.jparser.generator.Sources.literal;
import static com.github.xpenatan.jparser.generator.Sources.write;

final class WebModuleLoader {
    private WebModuleLoader() {
    }

    static void writeLoader(Recipe recipe, Path root, StringBuilder java) throws IOException {
        String dependencies = recipe.dependencies().stream()
                .map(dep -> "[" + literal(dep.library()) + ", " + literal(dep.abi()) + "]")
                .collect(Collectors.joining(", "));
        String script = "globalThis.jpRegister(%s, {factory:%s, dependencies:[%s], host:%s, main:%s, major:%d, check:%s, abi:%s});"
                .formatted(literal(recipe.library()), literal("jp_" + recipe.library()), dependencies, literal(recipe.webHost()),
                        recipe.webMain(), recipe.abiMajor(), literal("_" + recipe.fingerprintSymbol()), literal(recipe.abiFingerprint()));
        write(root.resolve("loaders/wasm/" + recipe.library() + ".loader.js"), script);
        // The same definition is discoverable when the game uses a stock TeaVM launcher.
        String service = "com.github.xpenatan.jparser.loader.web.WebLibrary";
        String provider = recipe.bindingPackage() + "." + recipe.bindingClass() + "$Provider";
        write(root.resolve("resources/META-INF/services/" + service), provider + "\n");
        write(root.resolve("resources/META-INF/gdx-teavm.properties"), "# Include sibling native classifier resources\n");
        java.append("""
                    public static final class Provider implements %s {
                        @Override
                        public void register() {
                            define();
                        }

                %s        @JSBody(script = %s)
                        private static native void define();

                    }

                """.formatted(service, heading("JS", "NATIVE", script), literal(script)));
    }

}
