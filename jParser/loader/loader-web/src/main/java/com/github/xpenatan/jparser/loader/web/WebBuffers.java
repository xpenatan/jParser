package com.github.xpenatan.jparser.loader.web;

import java.nio.ByteBuffer;
import org.teavm.jso.JSBody;
import org.teavm.jso.JSObject;
import org.teavm.jso.typedarrays.Uint8Array;

/** Synchronous access to direct NIO storage in a loaded jParser library. */
public final class WebBuffers {
    private WebBuffers() {
    }

    /**
     * Returns the current byte offset for a synchronous call, or zero for a different heap.
     * Keep the owner reachable until the call returns. Never retain or free this pointer.
     * The range starts at the position and leaves the buffer state unchanged.
     * Set write when the native function may change the bytes.
     */
    public static long address(String library, ByteBuffer buffer, int bytes, boolean write) {
        if (!buffer.isDirect() || bytes < 0 || bytes > buffer.remaining() || (write && buffer.isReadOnly())) {
            throw new IllegalArgumentException("Invalid direct buffer range");
        }
        Uint8Array view = Uint8Array.fromJavaBuffer(buffer);
        if (!sameMemory(library, view)) return 0;
        return (long) view.getByteOffset() + buffer.position();
    }

    /** Refresh cached typed arrays on entry after an unrelated Java allocation grew the memory. */
    @JSBody(params = {"module"}, script = "if (module.jpRefresh) module.jpRefresh();")
    public static native void refresh(JSObject module);

    @JSBody(params = {"library", "view"}, script = """
            const module = globalThis.jpReadyModules[library];
            if (module && module.jpRefresh) module.jpRefresh();
            return !!module && view.buffer === module.HEAP8.buffer;
            """)
    private static native boolean sameMemory(String library, Uint8Array view);

}
