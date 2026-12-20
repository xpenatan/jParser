package com.github.xpenatan.jparser.ffm;

import com.github.xpenatan.jparser.model.Recipe;
import static com.github.xpenatan.jparser.generator.Sources.*;

final class FfmBytes {
    static void append(Recipe r,StringBuilder java) {
        String p = r.bytesPrefix();
        java.append("""
                    private static final MethodHandle bytesCreate = bind("@create", FunctionDescriptor.of(JAVA_LONG,JAVA_INT));
                    private static final MethodHandle bytesData = bind("@data", FunctionDescriptor.of(ADDRESS,JAVA_LONG));
                    private static final MethodHandle bytesSize = bind("@size", FunctionDescriptor.of(JAVA_INT,JAVA_LONG));
                    private static final MethodHandle bytesFree = bind("@free", FunctionDescriptor.ofVoid(JAVA_LONG));

                """.replace("@",p));
        method(java,"long copyBytesIn(byte[] bytes)","""
                long handle = (long) bytesCreate.invokeExact(bytes.length);
                if (handle == 0 || bytes.length == 0) return handle;
                try {
                    MemorySegment data = (MemorySegment) bytesData.invokeExact(handle);
                    data.reinterpret(bytes.length).copyFrom(MemorySegment.ofArray(bytes));
                    return handle;
                } catch (Throwable error) {
                    bytesFree.invokeExact(handle);
                    throw error;
                }""");
        method(java,"byte[] copyBytesOut(long handle)","""
                int size = (int) bytesSize.invokeExact(handle);
                if (size == 0) return new byte[0];
                MemorySegment data = (MemorySegment) bytesData.invokeExact(handle);
                return data.reinterpret(size).toArray(JAVA_BYTE);""");
        method(java,"void freeBytes(long handle)","bytesFree.invokeExact(handle);");
    }

    static void method(StringBuilder java,String signature,String body) {
        java.append(heading("JAVA","DOWNCALL",body)).append("    public static "+signature+" {\n        try {\n")
                .append(indent(body,12)).append("        } catch (RuntimeException | Error e) { throw e; } catch (Throwable e) { throw new com.github.xpenatan.jparser.api.JParserException(\"FFM byte transfer failed\", e); }\n    }\n\n");
    }
    private FfmBytes() {}
}
