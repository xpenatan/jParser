package com.github.xpenatan.jparser.web;

import com.github.xpenatan.jparser.model.Recipe;
import static com.github.xpenatan.jparser.generator.Sources.*;

final class WebBytes {
    static void append(Recipe r,StringBuilder java) {
        String array = "org.teavm.jso.typedarrays.Int8Array";
        java.append("    public static long copyBytesIn(byte[] bytes) { return Long.parseLong(writeBytes(module(), "+array+".copyFromJavaArray(bytes))); }\n\n")
                .append("    public static byte[] copyBytesOut(long handle) { return readBytes(module(), Long.toString(handle)).copyToJavaArray(); }\n\n")
                .append("    public static void freeBytes(long handle) { releaseBytes(module(), Long.toString(handle)); }\n\n");
        String p = "module._"+r.bytesPrefix();
        method(java,"String writeBytes(JSObject module, "+array+" bytes)","bytes","""
                var handle = @create(bytes.length);
                if (handle !== 0n && bytes.length) {
                    try { module.HEAP8.set(bytes, @data(handle)); }
                    catch (error) { @free(handle); throw error; }
                }
                return handle.toString();""".replace("@",p));
        method(java,array+" readBytes(JSObject module, String value)","value","""
                var handle = BigInt(value);
                var start = @data(handle);
                return module.HEAP8.slice(start, start + @size(handle));""".replace("@",p));
        method(java,"void releaseBytes(JSObject module, String value)","value",p+"free(BigInt(value));");
    }

    static void method(StringBuilder java,String signature,String arg,String body) {
        java.append(heading("JS","NATIVE",body)).append("    @JSBody(params = {\"module\", \""+arg+"\"}, script = ")
                .append(literal(body)).append(")\n    private static native "+signature+";\n\n");
    }
    private WebBytes() {}
}
