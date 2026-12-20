package demo.game.scenarios;

import com.github.xpenatan.jparser.api.JParserException;
import demo.testlib.FieldTest;
import demo.testlib.SampleValue;
import demo.testlib.TestLib;
import java.nio.ByteBuffer;

public final class RawArrayCalls {
    public static void verify(TestLib api) {
        int[] inputs = {3, 5, 99};
        float[] outputs = {2.0f, -1.0f, 8.0f};
        FieldTest fields = api.createFieldTest(7, inputs, outputs, 2);
        try {
            SampleValue value = api.createSampleValue(8, 0);
            try {
                check(fields.getInitial() == 8, "mixed constructor");
                check(api.sumPointers(new SampleValue[]{value, null, value}, 3) == 16, "pointer to pointer array");
                check(api.sumPointers(new SampleValue[0], 0) == 0, "empty object array");
            } finally {
                value.dispose();
            }
        } finally {
            fields.dispose();
        }
        api.mixArrays(inputs, outputs, 2);
        check(inputs[0] == 3 && inputs[1] == 5 && outputs[0] == 5.0f && outputs[1] == 4.0f && outputs[2] == 8.0f, "raw array prefix");
        boolean[] flags = {true, false, false};
        api.flipFlags(flags, 2);
        check(!flags[0] && flags[1] && !flags[2], "contiguous bool storage");
        for (int count : new int[]{-1, 3}) {
            try {
                api.mixArrays(inputs, new float[2], count);
                throw new RuntimeException("Invalid raw array count accepted");
            } catch (JParserException expected) {}
        }
        verifyBuffers(api);
    }

    private static void verifyBuffers(TestLib api) {
        byte[] bytes = new byte[16];
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        api.updateBytes(buffer, 16, (byte) 17);
        buffer.position(2);
        buffer.limit(6);
        api.updateShorts(buffer, 2, (short) 0x1234);
        check(bytes[1] == 17 && bytes[2] == 0x34 && bytes[3] == 0x12 && bytes[5] == 0x12 && bytes[6] == 17, "short slice");
        buffer.limit(12);
        buffer.position(4);
        api.updateInts(buffer, 1, 0x11223344);
        check(bytes[3] == 0x12 && bytes[4] == 0x44 && bytes[5] == 0x33 && bytes[6] == 0x22 && bytes[7] == 0x11 && bytes[8] == 17, "int slice");
        api.updateFloats(buffer, 2, 1.5f);
        check(bytes[4] == 0 && bytes[5] == 0 && bytes[6] == -64 && bytes[7] == 63 && bytes[11] == 63 && bytes[12] == 17, "float slice");
        check(buffer.position() == 4 && buffer.limit() == 12, "buffer range");
        ByteBuffer direct = ByteBuffer.allocateDirect(12);
        direct.position(4);
        api.updateInts(direct, 2, 0x11223344);
        check(direct.get(3) == 0 && direct.get(4) == 0x44 && direct.get(11) == 0x11
                && direct.position() == 4 && direct.limit() == 12, "direct buffer copy-back");
        ByteBuffer input = ByteBuffer.wrap(new byte[]{1, 0, 0, 0, 2, 0, 0, 0}).asReadOnlyBuffer();
        api.mixArrays(input, buffer, 2);
        check(bytes[6] == 32 && bytes[7] == 64 && bytes[10] == 96 && bytes[11] == 64, "readonly input and writable output");
        reject(api, buffer.asReadOnlyBuffer(), 2);
        reject(api, buffer, 3);
        buffer.position(2);
        reject(api, buffer, 1);
        buffer.position(4);
        buffer.limit(11);
        reject(api, buffer, 1);
        check(bytes[6] == 32 && bytes[7] == 64, "rejected write changed data");
    }

    private static void reject(TestLib api, ByteBuffer buffer, int count) {
        try {
            api.updateInts(buffer, count, 0);
            throw new RuntimeException("Invalid raw buffer accepted");
        } catch (JParserException expected) {}
    }

    private static void check(boolean condition, String test) {
        if (!condition) throw new IllegalStateException(test);
    }

    private RawArrayCalls() {}
}
