package com.github.xpenatan.jparser.jni;

import static com.github.xpenatan.jparser.generator.Sources.*;
import com.github.xpenatan.jparser.model.Recipe;

final class JniBytes {
    static void append(Recipe r,StringBuilder java,StringBuilder cpp,String classSymbol) {
        String prefix = r.bytesPrefix();
        method(java,cpp,classSymbol,"long","jlong","copyBytesIn","byte[] bytes","jbyteArray bytes","""
                jsize size = env->GetArrayLength(bytes);
                uint64_t handle = @create(size);
                if (!handle) return 0;
                if (size) env->GetByteArrayRegion(bytes, 0, size, reinterpret_cast<jbyte*>(@data(handle)));
                if (env->ExceptionCheck()) { @free(handle); return 0; }
                return static_cast<jlong>(handle);""".replace("@",prefix));
        method(java,cpp,classSymbol,"byte[]","jbyteArray","copyBytesOut","long handle","jlong handle","""
                int32_t size = @size(handle);
                jbyteArray result = env->NewByteArray(size);
                if (result && size) env->SetByteArrayRegion(result, 0, size, reinterpret_cast<jbyte*>(@data(handle)));
                return result;""".replace("@",prefix));
        method(java,cpp,classSymbol,"void","void","freeBytes","long handle","jlong handle",prefix+"free(handle);");
    }

    static void method(StringBuilder java,StringBuilder cpp,String clazz,String javaType,String nativeType,String name,String param,String cParam,String body) {
        java.append(heading("CPP","NATIVE",body)).append("    public static native "+javaType+" "+name+"("+param+");\n\n");
        cpp.append("extern \"C\" JNIEXPORT "+nativeType+" JNICALL Java_"+clazz+"_"+name+"(JNIEnv* env, jclass bindingClass, "+cParam+") {\n")
                .append(indent(body,4)).append("}\n\n");
    }
    private JniBytes() {}
}
