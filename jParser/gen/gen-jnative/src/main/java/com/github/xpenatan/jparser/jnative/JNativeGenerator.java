package com.github.xpenatan.jparser.jnative;

import com.github.xpenatan.jparser.generator.BindingGenerator;
import com.github.xpenatan.jparser.model.*;
import static com.github.xpenatan.jparser.generator.Sources.*;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

public final class JNativeGenerator implements BindingGenerator {
    /** The final link determines which logical libraries a jNative executable can open. */
    public static void writeLibraryLoader(List<Recipe> libraries, Path root) throws IOException {
        var cases = new StringBuilder();
        for (Recipe recipe : libraries) {
            cases.append("            case ").append(literal(recipe.library())).append(" -> ")
                    .append(recipe.bindingType()).append(".ensureReady();\n");
        }
        write(root.resolve("java/com/github/xpenatan/jparser/loader/JParserLibraryLoader.java"), """
                package com.github.xpenatan.jparser.loader;

                import java.util.function.Consumer;

                public final class JParserLibraryLoader {
                    private JParserLibraryLoader() {}

                    public static void load(String library) {
                        switch (library) {
                %s            default -> throw new com.github.xpenatan.jparser.api.JParserException("Unknown jParser library: " + library);
                        }
                    }

                    public static void loadAsync(String library, Runnable ready, Consumer<Throwable> failed) {
                        new Thread(() -> {
                            try {
                                load(library);
                            } catch (Throwable error) {
                                failed.accept(error);
                                return;
                            }
                            ready.run();
                        }).start();
                    }
                }
                """.formatted(cases));
    }

    public static String importHeader(Recipe recipe) {
        return "jp_" + recipe.javaPackage().replace('.', '_') + "_" + recipe.library() + ".h";
    }

    @Override
    public void generate(Recipe r, Path root) throws IOException {
        String name = r.bindingClass();
        writePlatformApi(r, root.resolve("java"), "JNative");
        String header = importHeader(r);
        StringBuilder java = new StringBuilder(bindingPackageLine(r)).append("import com.github.xpenatan.jnative.interop.NativeImport;\n")
                .append("import com.github.xpenatan.jnative.interop.NativeInclude;\n\n@NativeInclude(\"").append(header)
                .append("\")\npublic final class ").append(name).append(" {\n")
                .append("    public static void ensureReady() {\n")
                .append("        if (checkAbi() == 0) throw new com.github.xpenatan.jparser.api.JParserException(\"").append(r.library()).append(" jNative ABI mismatch\");\n")
                .append("    }\n\n");
        String check = "return std::strcmp("+r.fingerprintSymbol()+"(), "+literal(r.abiFingerprint())+") == 0;";
        String verifySymbol = "jp_jnative_"+r.library()+"_check_abi";
        java.append(heading("CPP","NATIVE",check)).append("    @NativeImport(").append(literal(verifySymbol))
                .append(")\n    private static native int checkAbi();\n\n");
        StringBuilder include = new StringBuilder("#pragma once\n#include <cstring>\n#include <").append(r.abiHeader()).append(">\n\n")
                .append("extern \"C\" inline int32_t ").append(verifySymbol).append("(void) {\n").append(indent(check,4)).append("}\n\n");
        java.append("    public static String native_target() { return \"JNATIVE\"; }\n\n");
        java.append("    public static int jParserMemory() { return 0; }\n\n");
        if (r.usesBytes()) JNativeBytes.append(r,java,include);
        if (r.usesListeners()) JNativeListeners.append(r,java,include);
        for (var op : r.targetOperations()) {
            if (op.block("JNATIVE","REMOVE") != null) continue;
            requireImplementation(op,"JNATIVE");
            java.append(additions(op,"JNATIVE"));
            String replace = javaOverride(r,op,"JNATIVE");
            if (replace != null) { java.append(replace); continue; }
            var b = op.block("JNATIVE","NATIVE");
            boolean bridgeNeeded = b != null || !importType(op.wireResult()).equals(op.wireResult().c)
                    || op.wireParameters().stream().anyMatch(p -> !importType(p.type()).equals(p.type().c));
            String symbol = bridgeNeeded ? bridge(op,"jnative") : op.symbol();
            var arguments = op.wireParameters().stream().map(p -> importType(p.type())+" "+p.name()).toList();
            String decl = importType(op.wireResult())+" "+symbol+"("+(arguments.isEmpty() ? "void" : String.join(", ",arguments))+")";
            String nativeBody = b != null ? b.body() : returned(op.wireResult(),op.symbol()+"("+op.args()+")");
            if (bridgeNeeded) include.append("extern \"C\" inline ").append(decl).append(" {\n").append(indent(nativeBody,4)).append("}\n\n");
            String nativeName = op.hook() + "Import";
            String parameters = params(op.wireParameters());
            java.append("    public static ").append(op.wireResult().java).append(" ").append(op.hook()).append("(")
                    .append(parameters).append(") {\n        ").append(returned(op.wireResult(),nativeName+"("+op.args()+")")).append("\n    }\n\n")
                    .append(heading(bridgeNeeded ? "CPP" : "C","NATIVE",bridgeNeeded ? nativeBody : decl+";"))
                    .append("    @NativeImport(").append(literal(symbol)).append(")\n    private static native ")
                    .append(op.wireResult().java).append(" ").append(nativeName).append("(").append(parameters).append(");\n\n");
        }
        write(bindingFile(root.resolve("java"),r),java.append("}\n").toString());
        write(root.resolve("native").resolve(header),include.toString());
    }

    private static String importType(NativeType type) {
        return switch (type) {
            case HANDLE -> "int64_t";
            case BOOL, BYTE, CHAR, SHORT -> "int32_t";
            default -> type.c;
        };
    }
}
