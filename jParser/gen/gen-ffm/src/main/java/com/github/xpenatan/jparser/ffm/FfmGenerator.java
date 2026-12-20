package com.github.xpenatan.jparser.ffm;

import com.github.xpenatan.jparser.generator.BindingGenerator;
import com.github.xpenatan.jparser.model.*;
import static com.github.xpenatan.jparser.generator.Sources.*;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Locale;

public final class FfmGenerator implements BindingGenerator {
    @Override
    public void generate(Recipe r, Path root) throws IOException {
        String name = r.bindingClass();
        writePlatformApi(r, root.resolve("java"), "Ffm");
        String check = "MemorySegment value = (MemorySegment) bind("+literal(r.fingerprintSymbol())+", FunctionDescriptor.of(ADDRESS)).invokeExact();\n"
                +"String actual = value.equals(MemorySegment.NULL) ? \"null\" : value.reinterpret(65).getString(0);\n"
                +"if (!"+literal(r.abiFingerprint())+".equals(actual)) throw new UnsatisfiedLinkError("+literal(r.library()+" FFM ABI mismatch: expected "+r.abiFingerprint()+", loaded ")+" + actual);";
        boolean hasCritical = r.settings() != null && r.settings().calls().values().stream().anyMatch(GenerationSettings.Call::critical);
        StringBuilder java = new StringBuilder(bindingPackageLine(r)).append("""
                import com.github.xpenatan.jparser.runtime.NativeLibraries;
                import java.lang.foreign.*;
                import java.lang.invoke.MethodHandle;
                import static java.lang.foreign.ValueLayout.*;

                """).append("public final class ").append(name).append(" {\n")
                .append("    static { NativeLibraries.load(").append(name).append(".class, ").append(literal(r.library())).append(", false, System::load); }\n")
                .append("    private static final SymbolLookup symbols = SymbolLookup.loaderLookup();\n")
                .append("    private static final Linker linker = Linker.nativeLinker();\n")
                .append("    static { checkAbi(); }\n\n    public static void ensureReady() {}\n\n")
                .append(heading("JAVA","DOWNCALL",check)).append("    private static void checkAbi() {\n        try {\n").append(indent(check,12))
                .append("        } catch (RuntimeException | Error e) { throw e; } catch (Throwable e) { throw new com.github.xpenatan.jparser.api.JParserException(\"FFM ABI check failed\", e); }\n    }\n\n")
                .append("    private static MethodHandle bind(String name, FunctionDescriptor signature").append(hasCritical ? ", Linker.Option... options" : "").append(") {\n")
                .append("        return linker.downcallHandle(symbols.find(name).orElseThrow(() -> new UnsatisfiedLinkError(name)), signature").append(hasCritical ? ", options" : "").append(");\n    }\n\n");
        StringBuilder cpp = new StringBuilder("#include <").append(r.abiHeader()).append(">\n\n");
        java.append("    public static String native_target() { return \"FFM\"; }\n\n");
        java.append("    public static int jParserMemory() { return 0; }\n\n");
        if (r.usesBytes()) FfmBytes.append(r,java);
        if (r.usesListeners()) FfmListeners.append(r,java);
        if (r.settings() != null) {
            FfmSupport.generate(r, root.resolve("java"));
        }
        if (r.operations().stream().anyMatch(op -> op.block("FFM","NATIVE") != null)) {
            cpp.append("extern void jp_" + r.library() + "_ffm_error(int);\n");
            for (var header : r.cppIncludes()) cpp.append("#include ").append(header).append("\n");
        }
        int n = 0;
        for (var op : r.targetOperations()) {
            if (op.block("FFM","REMOVE") != null) continue;
            requireImplementation(op,"FFM");
            java.append(additions(op,"FFM"));
            String replace = javaOverride(r,op,"FFM");
            if (replace != null) { java.append(replace); continue; }
            var custom = op.block("FFM","NATIVE");
            String symbol = r.ffmSymbol(op);
            var policy = r.ffmCall(op);
            boolean critical = policy != null && policy.critical();
            if (r.settings() != null && r.settings().logMethods())
                System.out.println("FFM " + op.key() + (critical ? " critical " : " ordinary ")
                        + (policy == null ? "internal" : policy.decision()));
            if (custom != null) {
                cpp.append("extern \"C\" JP_").append(r.library().toUpperCase(Locale.ROOT)).append("_API ")
                        .append(prototype(op,symbol));
                if (op.definesFfmExport()) cpp.append(";\n").append(custom.body()).append("\n\n");
                else {
                    String setError = "jp_" + r.library() + "_ffm_error";
                    cpp.append(" {\n    " + setError + "(0);\n    try {\n").append(indent(custom.body(), 8))
                       .append("    } catch (...) {\n        " + setError + "(1);\n")
                       .append(op.wireResult() == NativeType.VOID ? "" : "        return {};\n")
                       .append("    }\n}\n\n");
                }
            }
            var type = op.wireResult();
            var layouts = new ArrayList<String>();
            boolean textResult = policy != null && policy.maxBytes() > 0;
            if (type != NativeType.VOID) layouts.add(textResult ? "ADDRESS" : type.layout);
            var args = new ArrayList<String>();
            var parameters = new ArrayList<String>();
            var checks = new StringBuilder();
            for (var p : op.wireParameters()) {
                String id = p.name();
                if (policy != null && policy.direct().contains(id)) {
                    var input = op.parameters().stream().filter(a -> a.name().equals(id)).findFirst().orElseThrow();
                    boolean writable = input.reference() == null || !input.reference().inputOnly();
                    checks.append("if (").append(id).append(" == null || !").append(id).append(".isDirect()")
                          .append(writable ? " || " + id + ".isReadOnly()" : "").append(" || ")
                          .append(id).append(".remaining() < ").append(input.minBytes()).append(") throw new com.github.xpenatan.jparser.api.JParserException(")
                          .append(literal(op.key() + " invalid direct buffer " + id)).append(");\n");
                    parameters.add("java.nio.ByteBuffer " + id);
                    layouts.add("ADDRESS");
                    layouts.add("JAVA_INT");
                    args.add("MemorySegment.ofBuffer(" + id + ")");
                    args.add(id + ".remaining()");
                } else if (policy != null && policy.strings().contains(id)) {
                    parameters.add("String " + id);
                    layouts.add("ADDRESS");
                    checks.append("if (" + id + " != null && " + id + ".indexOf(0) >= 0) throw new com.github.xpenatan.jparser.api.JParserException(\"NUL in " + id + "\");\n");
                    args.add("(MemorySegment) (" + id + " == null ? MemorySegment.NULL : __arena.allocateFrom(" + id + "))");
                } else {
                    parameters.add(p.type().java + " " + id);
                    layouts.add(p.type().layout);
                    args.add(id);
                }
            }
            String lookup = "bind(" + literal(symbol) + ", FunctionDescriptor." + (type == NativeType.VOID ? "ofVoid" : "of") + "(" + String.join(", ",layouts) + ")" + (critical ? ", Linker.Option.critical(false)" : "") + ")";
            String field = "call" + n++;
            String invoke = field + ".invokeExact(" + String.join(", ", args) + ")";
            String body = textResult
                    ? "MemorySegment __jpText = (MemorySegment) " + invoke + ";\nreturn __jpText.equals(MemorySegment.NULL) ? null : __jpText.reinterpret(" + policy.maxBytes() + "L).getString(0);\n"
                    : returned(type,(type == NativeType.VOID ? "" : "(" + type.java + ") ") + invoke);
            if (policy != null && !policy.strings().isEmpty())
                body = "try (Arena __arena = Arena.ofConfined()) {\n" + indent(body, 4) + "}\n";
            body = checks + body;
            java.append("    private static final MethodHandle ").append(field).append(" = ").append(lookup).append(";\n\n")
                    .append(heading(custom == null ? "JAVA" : "CPP", custom == null ? "DOWNCALL" : "NATIVE",custom == null ? lookup + "\n" + body : custom.body()))
                    .append("    public static ").append(textResult ? "String" : type.java).append(" ").append(op.hook()).append("(")
                    .append(String.join(", ", parameters)).append(") {\n        try {\n").append(indent(body,12))
                    .append("        } catch (RuntimeException | Error error) { throw error;\n")
                    .append("        } catch (Throwable error) {\n            throw new com.github.xpenatan.jparser.api.JParserException(").append(literal(symbol))
                    .append(", error);\n        }\n    }\n\n");
        }
        write(bindingFile(root.resolve("java"),r),java.append("}\n").toString());
        write(root.resolve("cpp").resolve(r.library()+"_ffm.cpp"),cpp.toString());
    }
}
