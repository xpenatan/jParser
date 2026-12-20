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
        writeApi(recipe, directory, false, false);
    }

    public static void writePlatform(Recipe recipe, Path directory) throws IOException {
        writePlatform(recipe, directory, false);
    }

    static void writePlatform(Recipe recipe, Path directory, boolean ffm) throws IOException {
        writeApi(recipe, directory, true, ffm);
    }

    private static void writeApi(Recipe recipe, Path directory, boolean platform, boolean ffm) throws IOException {
        if (recipe.settings() != null && recipe.settings().trace()) {
            write(javaFile(directory, recipe, "GenerationDebugListener"), packageLine(recipe) + """
                    public final class GenerationDebugListener {
                        public interface Listener { void onCall(String owner, String method, Object[] args); }
                        private static volatile Listener listener;
                        public static void setListener(Listener value) { listener = value; }
                        public static void clearListener() { listener = null; }
                        public static Listener current() { return listener; }
                        private GenerationDebugListener() {}
                    }
                    """);
        }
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
                    + (recipe.splitPackages() ? "public " : "") + "interface " + recipe.lifetimeName() + " { boolean jParserAlive(); }\n");
        }
        write(javaFile(directory, recipe, recipe.facade()), libraryFacade(recipe, methods, platform, ffm));
        for (String owner : recipe.owners()) {
            NativeHandleSource.writeHandle(recipe, owner, directory, platform, ffm);
        }
    }

    static final String STUB = "throw new UnsupportedOperationException(\"Compile-only jParser API\");\n";

    static String apiPackage(Recipe recipe, boolean platform) {
        return apiPackage(recipe, platform, recipe.facade());
    }

    static String apiPackage(Recipe r, boolean platform, String owner) {
        String pkg = r.ownerPackage(owner);
        var lines = new StringBuilder("package " + pkg + ";\n\n");
        if (!pkg.equals(r.javaPackage())) lines.append("import " + r.javaPackage() + ".*;\n");
        if (r.splitPackages()) for (var other : r.owners()) {
            if (!pkg.equals(r.ownerPackage(other)) && !r.ownerPackage(other).equals(r.javaPackage()))
                lines.append("import " + r.ownerPackage(other) + "." + other + ";\n");
        }
        if (platform) lines.append("import " + r.bindingType() + ";\n\n");
        return lines.toString();
    }

    static String trace(Recipe r, Operation op) {
        if (r.settings() == null || !r.settings().trace()) return "";
        return "var __trace = GenerationDebugListener.current();\nif (__trace != null) __trace.onCall("
                + literal(op.owner()) + ", " + literal(op.name()) + ", new Object[]{" + args(op.parameters()) + "});\n";
    }

    private static String libraryFacade(Recipe recipe, List<Operation> methods, boolean platform, boolean ffm) {
        var source = new StringBuilder(apiPackage(recipe, platform)).append("public final class ").append(recipe.facade()).append(" {\n");
        source.append("    public ").append(recipe.facade()).append("() {\n")
                .append(indent(platform ? recipe.bindingClass() + ".ensureReady();\n" : STUB, 8)).append("    }\n\n");
        long owners = recipe.operations().stream().filter(o -> o.kind() == Kind.CREATE && !recipe.helper(o.owner())).map(Operation::owner).distinct().count();
        for (var method : methods) {
            if (recipe.helper(method.owner())) continue;
            if (method.kind() == Kind.CREATE) {
                String name = owners > 1 ? "create" + method.owner() : "create";
                source.append("    public ").append(method.owner()).append(" ").append(name);
            } else if (method.kind() == Kind.STATIC) {
                source.append("    public ").append(method.javaResult()).append(" ").append(method.name());
            } else {
                continue;
            }
            source.append("(").append(params(method.parameters())).append(") {\n")
                    .append(indent(platform ? trace(recipe, method) + ByteTransfers.publicBody(recipe, method, method.owner(), ffm) : STUB, 8)).append("    }\n\n");
        }
        return source.append("}\n").toString();
    }

}
