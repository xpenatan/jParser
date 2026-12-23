package demo.game.wasm;

import com.github.xpenatan.jparser.loader.web.WebBuffers;
import demo.game.SharedLibApp;
import demo.shared.corelib.CoreApi;
import demo.shared.label.LabelApi;
import demo.shared.reader.ReaderApi;
import demo.shared.writer.WriterApi;
import java.nio.ByteBuffer;
import org.teavm.jso.JSBody;
import org.teavm.jso.JSFunctor;
import org.teavm.jso.JSObject;

/** Verifies a live NIO allocation through the actual C++ side modules. */
public final class WasmMain {
    private WasmMain() {
    }

    public static void main(String[] args) {
        // Keep the original allocation alive across the asynchronous side-module loads.
        ByteBuffer owner = ByteBuffer.allocateDirect(4 * 1024 * 1024);
        ByteBuffer guard = ByteBuffer.allocateDirect(1024 * 1024 + 173);
        for (int i = 0; i < owner.capacity(); i++) owner.put(i, (byte)(i * 31 + 7));
        for (int i = 0; i < guard.capacity(); i++) guard.put(i, (byte)(i * 23 + 11));
        SharedLibApp.runAsync(() -> {
            verify(owner);
            owner.clear();
            for (int i = 0; i < owner.capacity(); i++) {
                if ((i < 10 || i > 15) && owner.get(i) != (byte)(i * 31 + 7)) {
                    throw new AssertionError("Existing direct buffer changed at " + i);
                }
            }
            for (int i = 0; i < guard.capacity(); i++) {
                if (guard.get(i) != (byte)(i * 23 + 11)) throw new AssertionError("Guard changed at " + i);
            }
        });
    }

    private static void verify(ByteBuffer owner) {
        var writer = new WriterApi();
        var reader = new ReaderApi();
        var core = new CoreApi();
        var label = new LabelApi();
        if (!core.memory().sharesMemoryWith(writer.memory()) || !core.memory().sharesMemoryWith(reader.memory())) {
            throw new AssertionError("The reader and writer must use the corelib heap");
        }
        owner.put(10, (byte) 11).put(12, (byte) 0).put(13, (byte) 0).put(15, (byte) 12);
        owner.position(7).limit(20);
        var slice = owner.slice().position(2).slice().position(2).limit(6);
        slice.put(2, (byte) 5).put(5, (byte) 8);
        long start = address(slice, true);
        if (start != address(owner, false) + 4 || writer.stamp(start, slice.remaining()) != start
                || owner.get(11) != 89 || slice.get(2) != 89) {
            throw new AssertionError("Native write did not reach the original direct buffer");
        }
        owner.put(11, (byte) 72);
        var readOnly = slice.asReadOnlyBuffer();
        if (reader.firstByte(address(readOnly, false), readOnly.remaining()) != 72) {
            throw new AssertionError("Native reader did not see the Java write");
        }
        long labelOffset = WebBuffers.address("label", slice, slice.remaining(), false);
        if (labelOffset != (core.memory().sharesMemoryWith(label.memory()) ? start : 0)) {
            throw new AssertionError("Label heap mismatch");
        }
        if (labelOffset != 0 && label.firstByte(labelOffset, slice.remaining()) != 72) {
            throw new AssertionError("Shared label could not read the direct buffer");
        }
        expectRejected(readOnly, true);
        expectRejected(ByteBuffer.allocate(4), false);

        // A new allocation as large as the entire current heap has to grow it.
        // Reacquire views after growth. The original Wasm offset must still work.
        int before = memorySize();
        ByteBuffer large = ByteBuffer.allocateDirect(before);
        large.put(0, (byte) 37);
        large.put(before - 1, (byte) 41);
        if (reader.firstByte(address(large, false), large.remaining()) != 37 || memorySize() <= before
                || address(slice, false) != start || reader.firstByte(start, 4) != 72) {
            throw new AssertionError("Direct storage did not survive memory growth");
        }
        owner.put(11, (byte) 5);
        if (writer.stamp(start, 4) != start || readOnly.get(2) != 89 || large.get(before - 1) != 41) {
            throw new AssertionError("Native write after memory growth failed");
        }

        // Native qsort calls a Java comparator which re-enters the C++ reader.
        sort((int) start, slice.remaining(), (a, b) -> reader.firstByte(Integer.toUnsignedLong(a), 1)
                - reader.firstByte(Integer.toUnsignedLong(b), 1));
        if (slice.get(2) != 0 || slice.get(3) != 0 || slice.get(4) != 8 || slice.get(5) != 89) {
            throw new AssertionError("Reentrant native sort did not update the original slice");
        }
        if (slice.position() != 2 || slice.limit() != 6 || owner.get(10) != 11 || owner.get(15) != 12) {
            throw new AssertionError("Direct slice bounds changed");
        }
    }

    @JSFunctor
    private interface Compare extends JSObject {
        int compare(int left, int right);

    }

    @JSBody(params = {"address", "length", "compare"}, script = """
            const host = globalThis.jpReadyModules.corelib;
            const fn = host.addFunction(compare, "iii");
            try {
                host.wasmExports.qsort(address, length, 1, fn);
            } finally {
                host.removeFunction(fn);
            }
            """)
    private static native void sort(int address, int length, Compare compare);

    private static void expectRejected(ByteBuffer buffer, boolean write) {
        try {
            address(buffer, write);
            throw new AssertionError("Invalid direct view accepted");
        } catch (IllegalArgumentException expected) {
            // No address may reach native code.
        }
    }

    private static long address(ByteBuffer buffer, boolean write) {
        long offset = WebBuffers.address("corelib", buffer, buffer.remaining(), write);
        if (offset == 0) throw new AssertionError("Direct buffer is outside the host heap");
        return offset;
    }

    @JSBody(script = "return globalThis.jpReadyModules.corelib.HEAP8.byteLength;")
    private static native int memorySize();

}
