package demo.game;

import com.github.xpenatan.jparser.api.JParserException;
import demo.testlib.TestLib;
import demo.testlib.NativeUtils;
import demo.testlib.FFMDowncallHelper;
import demo.testlib.ValueView;
import demo.testlib.natives.TestLibNatives;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.util.function.IntSupplier;
import java.nio.ByteBuffer;

public final class FfmMain {
    public static void main(String[] args) throws java.io.IOException {
        if (args.length != 0) {
            TestLibBenchmarks.run("ffm", args, new Downcalls());
            return;
        }
        if (!TestLibApp.run(FfmMain::verify)) System.exit(1);
    }

    private static final class Downcalls implements TestLibBenchmarks.Downcalls {
        public int handleCount() {
            int handles = 0;
            for (var field : TestLibNatives.class.getDeclaredFields())
                if (field.getType() == MethodHandle.class) handles++;
            return handles;
        }

        public IntSupplier read(ValueView view, boolean critical) {
            var signature = FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG);
            String symbol = "jp_testlib_v1_valueview_read";
            var handle = critical ? FFMDowncallHelper.downcallCritical(symbol, signature)
                                  : FFMDowncallHelper.downcallDefault(symbol, signature);
            return () -> {
                try {
                    return (int) handle.invokeExact(view.native_getAddressLong("FFM"));
                } catch (Throwable error) {
                    throw new AssertionError(error);
                }
            };
        }
    }

    private static void verify() {
        var api = new TestLib();
        var bytes = ByteBuffer.allocateDirect(8);
        long base = NativeUtils.address(bytes);
        bytes.position(2).limit(6);
        api.paintBytes(bytes);
        if (bytes.get(2) != 42 || bytes.get(5) != 99 || bytes.position() != 2 || bytes.limit() != 6
                || NativeUtils.address(bytes) != base) throw new AssertionError("Direct buffer slice");
        for (var invalid : new ByteBuffer[] { ByteBuffer.allocate(8), bytes.asReadOnlyBuffer(), bytes.slice(2, 1) }) {
            try {
                api.paintBytes(invalid);
                throw new AssertionError("Invalid direct buffer accepted");
            } catch (JParserException expected) {
                // Only a writable direct slice with at least three bytes is valid.
            }
        }
        try (var arena = Arena.ofConfined()) {
            var memory = arena.allocate(8);
            NativeUtils.copyFromByteBuffer(bytes, memory, 1, 4);
            var result = ByteBuffer.allocate(4);
            NativeUtils.copyToByteBuffer(memory, result, 1, 4);
            if (!bytes.equals(result)) throw new AssertionError("Native copy");
            NativeUtils.copyFromByteBuffer(bytes, memory, 8, 0);
            try {
                NativeUtils.copyToByteBuffer(memory, result, Long.MAX_VALUE, 1);
                throw new AssertionError("Invalid range accepted");
            } catch (IndexOutOfBoundsException expected) {
                // MemorySegment checks the full range.
            }
        }
        var text = api.createTextProbe();
        try {
            if (text.echoText(null) != null || !"é".equals(text.echoText("é"))) throw new AssertionError("C string");
            try {
                text.echoText("a\0b");
                throw new AssertionError("Embedded NUL accepted");
            } catch (JParserException expected) {
                // Embedded NUL is not a C string.
            }
        } finally {
            text.dispose();
        }
    }
}
