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
                .append("        } catch (RuntimeException | Error e) { throw e; } catch (Throwable e) { throw new IllegalStateException(e); }\n    }\n\n")
                .append("    private static MethodHandle bind(String name, FunctionDescriptor signature) {\n")
                .append("        return linker.downcallHandle(symbols.find(name).orElseThrow(() -> new UnsatisfiedLinkError(name)), signature);\n    }\n\n");
        StringBuilder cpp = new StringBuilder("#include <").append(r.abiHeader()).append(">\n\n");
        java.append("    public static String jParserTarget() { return \"FFM\"; }\n\n");
        if (r.usesBytes()) FfmBytes.append(r,java);
        if (r.usesListeners()) FfmListeners.append(r,java);
        int n = 0;
        for (var op : r.targetOperations()) {
            if (op.block("FFM","REMOVE") != null) continue;
            requireImplementation(op,"FFM");
            java.append(additions(op,"FFM"));
            String replace = javaOverride(r,op,"FFM");
            if (replace != null) { java.append(replace); continue; }
            var custom = op.block("FFM","NATIVE");
            String symbol = op.ffmSymbol();
            if (custom != null) {
                cpp.append("extern \"C\" JP_").append(r.library().toUpperCase(Locale.ROOT)).append("_API ")
                        .append(prototype(op,symbol));
                if (op.definesFfmExport()) cpp.append(";\n").append(custom.body()).append("\n\n");
                else cpp.append(" {\n").append(indent(custom.body(),4)).append("}\n\n");
            }
            var type = op.wireResult();
            var layouts = new ArrayList<String>();
            if (type != NativeType.VOID) layouts.add(type.layout);
            op.wireParameters().forEach(p -> layouts.add(p.type().layout));
            String lookup = "bind(" + literal(symbol) + ", FunctionDescriptor." + (type == NativeType.VOID ? "ofVoid" : "of") + "(" + String.join(", ",layouts) + "))";
            String field = "call" + n++;
            String body = returned(type,(type == NativeType.VOID ? "" : "(" + type.java + ") ") + field + ".invokeExact(" + op.args() + ")");
            java.append("    private static final MethodHandle ").append(field).append(" = ").append(lookup).append(";\n\n")
                    .append(heading(custom == null ? "JAVA" : "CPP", custom == null ? "DOWNCALL" : "NATIVE",custom == null ? lookup + "\n" + body : custom.body()))
                    .append("    public static ").append(type.java).append(" ").append(op.hook()).append("(")
                    .append(params(op.wireParameters())).append(") {\n        try {\n").append(indent(body,12))
                    .append("        } catch (Throwable error) {\n            throw new IllegalStateException(").append(literal(symbol))
                    .append(", error);\n        }\n    }\n\n");
        }
        write(bindingFile(root.resolve("java"),r),java.append("}\n").toString());
        write(root.resolve("cpp").resolve(r.library()+"_ffm.cpp"),cpp.toString());
    }
}
