package com.github.xpenatan.jparser.jni;

import com.github.xpenatan.jparser.generator.BindingGenerator;
import com.github.xpenatan.jparser.model.*;
import static com.github.xpenatan.jparser.generator.Sources.*;
import java.io.IOException;
import java.nio.file.Path;
import java.util.stream.Collectors;

public final class JniGenerator implements BindingGenerator {
    @Override
    public void generate(Recipe r, Path root) throws IOException {
        String name = r.bindingClass();
        writePlatformApi(r, root.resolve("java"), "Jni");
        StringBuilder java = new StringBuilder(bindingPackageLine(r)).append("import com.github.xpenatan.jparser.runtime.NativeLibraries;\n\n")
                .append("public final class ").append(name).append(" {\n")
                .append("    public static void ensureReady() {\n")
                .append("        NativeLibraries.loadJni(").append(name).append(".class, \"").append(r.library()).append("\", System::load, System::loadLibrary);\n")
                .append("        if (checkAbi() == 0) throw new UnsatisfiedLinkError(\"").append(r.library()).append(" JNI ABI mismatch\");\n")
                .append("    }\n\n");
        String check = "return std::strcmp("+r.fingerprintSymbol()+"(), "+literal(r.abiFingerprint())+") == 0;";
        java.append(heading("CPP","NATIVE",check)).append("    private static native int checkAbi();\n\n");
        StringBuilder cpp = new StringBuilder("#include <jni.h>\n#include <cstring>\n#include <").append(r.abiHeader()).append(">\n\n")
                .append("extern \"C\" JNIEXPORT jint JNICALL Java_").append(escape(r.bindingPackage().replace('.','/')+"/"+name))
                .append("_checkAbi(JNIEnv*, jclass) {\n").append(indent(check,4)).append("}\n\n");
        java.append("    public static String native_target() { return \"JNI\"; }\n\n");
        java.append("    public static int jParserMemory() { return 0; }\n\n");
        if (r.usesBytes()) JniBytes.append(r,java,cpp,escape(r.bindingPackage().replace('.','/')+"/"+name));
        if (r.usesListeners()) JniListeners.append(r,java,cpp,escape(r.bindingPackage().replace('.','/')+"/"+name));
        for (var op : r.targetOperations()) {
            if (op.block("JNI","REMOVE") != null) continue;
            requireImplementation(op,"JNI");
            java.append(additions(op,"JNI"));
            String replace = javaOverride(r,op,"JNI");
            if (replace != null) { java.append(replace); continue; }
            var type = op.wireResult();
            var custom = op.block("JNI","NATIVE");
            String call = op.symbol() + "(" + op.args() + ")";
            String body = custom != null ? custom.body() : type == NativeType.VOID ? call + ";" : "return static_cast<" + type.jni + ">(" + call + ");";
            java.append(heading("CPP","NATIVE",body)).append("    public static native ").append(type.java).append(" ")
                    .append(op.hook()).append("(").append(params(op.wireParameters())).append(");\n\n");
            String signature = op.wireParameters().stream().map(p -> p.type().descriptor).collect(Collectors.joining());
            cpp.append("extern \"C\" JNIEXPORT ").append(type.jni).append(" JNICALL Java_")
                    .append(escape(r.bindingPackage().replace('.', '/') + "/" + name)).append("_").append(escape(op.hook()))
                    .append("__").append(escape(signature)).append("(JNIEnv* env, jclass receiver");
            for (var p : op.wireParameters()) cpp.append(", ").append(p.type().jni).append(" ").append(p.name());
            cpp.append(") {\n").append(indent(body,4)).append("}\n\n");
        }
        write(bindingFile(root.resolve("java"),r),java.append("}\n").toString());
        write(root.resolve("cpp").resolve(r.library()+"_jni.cpp"),cpp.toString());
    }

    private static String escape(String text) {
        return text.replace("_","_1").replace(";","_2").replace("[","_3").replace('/','_');
    }
}
