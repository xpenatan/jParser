package com.github.xpenatan.jparser.generator;

import com.github.xpenatan.jparser.model.Recipe;
import com.github.xpenatan.jparser.model.Recipe.Kind;
import com.github.xpenatan.jparser.model.Recipe.Operation;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static com.github.xpenatan.jparser.generator.Sources.*;

public final class JavaApiSource {
    private JavaApiSource() {
    }

    static void writeApi(Recipe recipe, Path directory) throws IOException {
        writeApi(recipe, directory, false);
    }

    public static void writePlatform(Recipe recipe, Path directory) throws IOException {
        writeApi(recipe, directory, true);
    }

    private static void writeApi(Recipe recipe, Path directory, boolean platform) throws IOException {
        if (recipe.usesListeners()) {
            write(javaFile(directory, recipe, "IntListener"), packageLine(recipe)
                    + "public interface IntListener {\n    void accept(int value);\n\n}\n");
        }
        if (platform && !recipe.arrayTypes().isEmpty()) PrimitiveArrays.writeJava(recipe, directory);
        for (var enumeration : recipe.enumTypes()) EnumBindings.writeJava(recipe, enumeration, directory);
        for (var callback : recipe.callbacks()) CallbackFrames.writeJava(recipe, callback, directory, platform);
        var methods = recipe.owners().stream().flatMap(owner -> recipe.forOwner(owner).stream()).filter(Operation::exposed).flatMap(op -> op.publicForms().stream()).toList();
        if (platform && recipe.operations().stream().anyMatch(op -> op.kind() == Kind.INSTANCE || op.kind() == Kind.CREATE)) {
            write(javaFile(directory, recipe, recipe.lifetimeName()), packageLine(recipe)
                    + "interface " + recipe.lifetimeName() + " { boolean jParserAlive(); }\n");
        }
        write(javaFile(directory, recipe, recipe.facade()), libraryFacade(recipe, methods, platform));
        for (String owner : recipe.owners()) {
            NativeHandleSource.writeHandle(recipe, owner, directory, platform);
        }
    }

    static final String STUB = "throw new UnsupportedOperationException(\"Compile-only jParser API\");\n";

    static String apiPackage(Recipe recipe, boolean platform) {
        return packageLine(recipe) + (platform ? "import " + recipe.bindingType() + ";\n\n" : "");
    }

    private static String libraryFacade(Recipe recipe, List<Operation> methods, boolean platform) {
        var source = new StringBuilder(apiPackage(recipe, platform)).append("public final class ").append(recipe.facade()).append(" {\n");
        source.append("    public ").append(recipe.facade()).append("() {\n")
                .append(indent(platform ? recipe.bindingClass() + ".ensureReady();\n" : STUB, 8)).append("    }\n\n");
        long owners = recipe.operations().stream().filter(o -> o.kind() == Kind.CREATE).map(Operation::owner).distinct().count();
        for (var method : methods) {
            if (method.kind() == Kind.CREATE) {
                String name = owners > 1 ? "create" + method.owner() : "create";
                source.append("    public ").append(method.owner()).append(" ").append(name);
            } else if (method.kind() == Kind.STATIC) {
                source.append("    public ").append(method.javaResult()).append(" ").append(method.name());
            } else {
                continue;
            }
            source.append("(").append(params(method.parameters())).append(") {\n")
                    .append(indent(platform ? ByteTransfers.publicBody(recipe, method, method.owner()) : STUB, 8)).append("    }\n\n");
        }
        return source.append("}\n").toString();
    }

}
