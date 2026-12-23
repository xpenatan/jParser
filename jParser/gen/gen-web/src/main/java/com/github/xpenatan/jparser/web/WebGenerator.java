package com.github.xpenatan.jparser.web;

import com.github.xpenatan.jparser.generator.BindingGenerator;
import com.github.xpenatan.jparser.model.NativeType;
import com.github.xpenatan.jparser.model.Recipe;
import static com.github.xpenatan.jparser.generator.Sources.*;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class WebGenerator implements BindingGenerator {
    @Override
    public void generate(Recipe r, Path root) throws IOException {
        String name = r.bindingClass();
        writePlatformApi(r, root.resolve("java"), "Web");
        StringBuilder java = new StringBuilder(bindingPackageLine(r)).append("import org.teavm.jso.*;\nimport java.util.function.Consumer;\n\n")
                .append("public final class ").append(name).append(" {\n")
                .append("    private static JSObject module;\n\n")
                .append("    public static void ensureReady() { module(); }\n\n")
                .append("    private static JSObject module() {\n        if (module == null) module = loadedModule();\n")
                .append("        if (module == null) throw new com.github.xpenatan.jparser.api.JParserException(\"Open the web module first\");\n        com.github.xpenatan.jparser.loader.web.WebBuffers.refresh(module);\n        return module;\n    }\n\n")
                .append("    public static void open(Consumer<").append(r.facade()).append("> ready, Consumer<String> error) {\n")
                .append("        com.github.xpenatan.jparser.loader.JParserLibraryLoader.loadAsync(").append(literal(r.library()))
                .append(", () -> ready.accept(new ").append(r.facade()).append("()), failure -> error.accept(failure.getMessage()));\n    }\n\n");
        String lookup = "return (globalThis.jpReadyModules && globalThis.jpReadyModules[" + literal(r.library()) + "]) || null;";
        java.append(heading("JS", "NATIVE", lookup)).append("    @JSBody(script = ")
                .append(literal(lookup)).append(")\n    private static native JSObject loadedModule();\n\n");
        java.append("    public static String native_target() { return \"TEAVM\"; }\n\n");
        String memory = "return module.jpMemoryId;";
        java.append("    public static int jParserMemory() { return memoryId(module()); }\n")
                .append(heading("JS", "NATIVE", memory))
                .append("    @JSBody(params = {\"module\"}, script = ").append(literal(memory))
                .append(")\n    private static native int memoryId(JSObject module);\n\n");
        if (r.usesBytes()) {
            WebBytes.append(r, java);
        }
        if (r.usesListeners()) {
            WebListeners.append(r, java);
        }
        for (var operation : r.targetOperations()) {
            appendOperation(java, r, operation);
        }
        WebModuleLoader.writeLoader(r, root, java);
        write(bindingFile(root.resolve("java"), r), java.append("}\n").toString());
    }

    private static void appendOperation(StringBuilder java, Recipe r, Recipe.Operation op) {
        if (op.block("TEAVM", "REMOVE") != null) {
            return;
        }
        requireImplementation(op, "TEAVM");
        java.append(additions(op, "TEAVM"));
        String replace = javaOverride(r, op, "TEAVM");
        if (replace != null) {
            java.append(replace);
            return;
        }
        var type = op.wireResult();
        var custom = op.webBody();
        var javaArgs = new ArrayList<String>(List.of("module()"));
        var jsArgs = new ArrayList<String>();
        var jsNames = new ArrayList<String>(List.of("\"module\""));
        var decls = new ArrayList<String>(List.of("JSObject module"));
        for (var p : op.wireParameters()) {
            boolean large = wide(p.type());
            javaArgs.add(large ? "Long.toString(" + p.name() + ")" : p.name());
            jsArgs.add(large ? "BigInt(" + p.name() + ")" : p.name());
            jsNames.add(literal(p.name()));
            decls.add((large ? "String" : p.type().java) + " " + p.name());
        }
        String invocation = "module._" + op.symbol() + "(" + String.join(", ", jsArgs) + ")";
        String body = custom == null ? returned(type, wide(type) ? invocation + ".toString()" : invocation)
                : custom.body().replace("[MODULE]", "module");
        String stub = op.hook() + "Js";
        String call = stub + "(" + String.join(", ", javaArgs) + ")";
        java.append("    public static ").append(type.java).append(" ").append(op.hook()).append("(")
                .append(params(op.wireParameters())).append(") {\n        ")
                .append(returned(type, wide(type) ? "Long.parseLong(" + call + ")" : call)).append("\n    }\n\n")
                .append(heading("JS", "NATIVE", body)).append("    @JSBody(params = {").append(String.join(", ", jsNames))
                .append("}, script = ").append(literal(body)).append(")\n    private static native ")
                .append(wide(type) ? "String" : type.java).append(" ").append(stub).append("(")
                .append(String.join(", ", decls)).append(");\n\n");
    }

    private static boolean wide(NativeType type) {
        return type == NativeType.HANDLE || type == NativeType.LONG;
    }
}
