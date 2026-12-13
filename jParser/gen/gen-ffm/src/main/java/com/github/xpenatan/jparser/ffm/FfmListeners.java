package com.github.xpenatan.jparser.ffm;

import static com.github.xpenatan.jparser.generator.Sources.*;
import com.github.xpenatan.jparser.model.Recipe;

final class FfmListeners {
    static void append(Recipe r,StringBuilder java) {
        String p=r.listenerPrefix();
        java.append("""
                    private static final MethodHandle register = bind("@create",FunctionDescriptor.of(JAVA_LONG,ADDRESS,JAVA_LONG));
                    private static final MethodHandle current = bind("@current",FunctionDescriptor.of(JAVA_INT,JAVA_LONG));
                    private static final MethodHandle release = bind("@release",FunctionDescriptor.of(JAVA_LONG,JAVA_LONG));
                    private static final java.util.concurrent.ConcurrentMap<Long,Arena> registrations = new java.util.concurrent.ConcurrentHashMap<>();

                    private static int dispatch(IntListener callback, long context, int value) {
                        try { callback.accept(value); return 0; } catch (Throwable failure) { return -1; }
                    }

                """.replace("@",p));
        FfmBytes.method(java,"long retainListener(IntListener callback)","""
                Arena arena = Arena.ofShared();
                long handle = 0;
                try {
                    var lookup = java.lang.invoke.MethodHandles.lookup();
                    MethodHandle call = lookup.findStatic(lookup.lookupClass(), "dispatch",
                        java.lang.invoke.MethodType.methodType(int.class, IntListener.class, long.class, int.class)).bindTo(callback);
                    MemorySegment stub = linker.upcallStub(call, FunctionDescriptor.of(JAVA_INT,JAVA_LONG,JAVA_INT), arena);
                    handle = (long) register.invokeExact(stub, 0L);
                    if (handle == 0) { arena.close(); return 0; }
                    registrations.put(handle,arena);
                    return handle;
                } catch (Throwable error) {
                    if (handle != 0) { long ignored = (long)release.invokeExact(handle); }
                    arena.close();
                    throw error;
                }""");
        FfmBytes.method(java,"int listenerCurrent(long handle)","return (int) current.invokeExact(handle);");
        FfmBytes.method(java,"void releaseListener(long handle)","long ignored = (long) release.invokeExact(handle);\nregistrations.remove(handle).close();");
    }
    private FfmListeners() {}
}
