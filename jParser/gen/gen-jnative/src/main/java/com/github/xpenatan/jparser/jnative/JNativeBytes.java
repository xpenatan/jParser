package com.github.xpenatan.jparser.jnative;

import com.github.xpenatan.jparser.model.Recipe;
import static com.github.xpenatan.jparser.generator.Sources.*;

final class JNativeBytes {
    static void append(Recipe r,StringBuilder java,StringBuilder include) {
        include.append("#include \"jn_abi.h\"\n#include <cstring>\n#include <stdexcept>\n\n");
        String p = r.bytesPrefix();
        method(java,include,p+"copy_in","long","int64_t","copyBytesIn","byte[] bytes","jn_handle bytes","bytes","""
                jn_owned_buffer copy{};
                if (jn_bytes_copy(bytes, &copy) != JN_OK) throw std::runtime_error(jn_last_error());
                uint64_t handle = copy.size <= INT32_MAX ? @create(static_cast<int32_t>(copy.size)) : 0;
                if (handle && copy.size) std::memcpy(@data(handle), copy.data, copy.size);
                jn_buffer_free(&copy);
                return static_cast<int64_t>(handle);""".replace("@",p));
        method(java,include,p+"copy_out","byte[]","jn_handle","copyBytesOut","long handle","int64_t handle","handle","""
                jn_handle array = 0;
                if (jn_bytes_from_copy(@data(handle), @size(handle), &array) != JN_OK) throw std::runtime_error(jn_last_error());
                return array;""".replace("@",p));
        method(java,include,p+"release","void","void","freeBytes","long handle","int64_t handle","handle",p+"free(handle);");
    }

    static void method(StringBuilder java,StringBuilder inc,String symbol,String jType,String cType,String name,String param,String cParam,String arg,String body) {
        java.append("    public static "+jType+" "+name+"("+param+") { "+(jType.equals("void")?"":"return ")+name+"Import("+arg+"); }\n\n")
                .append(heading("CPP","NATIVE",body)).append("    @NativeImport("+literal(symbol)+")\n    private static native "+jType+" "+name+"Import("+param+");\n\n");
        inc.append("extern \"C\" inline "+cType+" "+symbol+"("+cParam+") {\n").append(indent(body,4)).append("}\n\n");
    }
    private JNativeBytes() {}
}
