package com.github.xpenatan.jparser.jnative;

import static com.github.xpenatan.jparser.generator.Sources.*;
import com.github.xpenatan.jparser.model.Recipe;

final class JNativeListeners {
    static void append(Recipe r,StringBuilder java,StringBuilder inc) {
        String p = r.listenerPrefix();
        String export = p+"java_dispatch";
        String dispatch = "int32_t result = -1;\nreturn "+export+"(context,value,&result) == JN_OK ? result : -1;";
        java.append(heading("CPP","NATIVE",dispatch)).append("    @com.github.xpenatan.jnative.interop.NativeExport("+literal(export)+")\n")
            .append("    public static int dispatch(IntListener callback, int value) {\n")
            .append("        try { callback.accept(value); return 0; } catch (Throwable error) { return -1; }\n    }\n\n");
        inc.append("#include \"jn_abi.h\"\n#include \"jnative_exports.h\"\n\n")
                .append("inline int32_t "+p+"notify(uint64_t context, int32_t value) {\n")
                .append(indent(dispatch,4)).append("}\n\n");
        JNativeBytes.method(java,inc,p+"retain_java","long","int64_t","retainListener","IntListener callback","jn_handle callback","callback","""
                jn_handle retained = 0;
                if (jn_retain(callback,&retained) != JN_OK) return 0;
                uint64_t handle = @create(@notify,retained);
                if (!handle) jn_release(retained);
                return static_cast<int64_t>(handle);""".replace("@",p));
        JNativeBytes.method(java,inc,p+"current_java","int","int32_t","listenerCurrent","long handle","int64_t handle","handle","return "+p+"current(handle);");
        JNativeBytes.method(java,inc,p+"release_java","void","void","releaseListener","long handle","int64_t handle","handle","jn_release("+p+"release(handle));");
    }
    private JNativeListeners() {}
}
