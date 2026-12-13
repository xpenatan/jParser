package com.github.xpenatan.jparser.generator;

import com.github.xpenatan.jparser.model.Recipe;
import java.io.IOException;
import java.nio.file.Path;

/** Writes one target's binding sources for a resolved library recipe. */
public interface BindingGenerator {
    void generate(Recipe recipe, Path output) throws IOException;

}
