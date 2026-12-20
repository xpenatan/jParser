package demo.game.scenarios;

import com.github.xpenatan.jparser.api.JParserException;
import demo.testlib.TestLib;
import java.nio.ByteBuffer;

public final class TransferCalls {
    private TransferCalls() {
    }

    public static void verify(TestLib api) {
        verifyBoundedWrite(api);
        String text = "A\u0000\u03b2";
        if (!("[" + text + "[").equals(api.surround("[", text)) || !api.surround("", "").isEmpty()) {
            throw new RuntimeException("Native string length, encoding or argument order changed");
        }
        ByteBuffer bytes = ByteBuffer.wrap(new byte[]{10, -1, 0, 7, 20});
        bytes.position(1);
        bytes.limit(4);
        api.reverseBytes(bytes);
        if (bytes.position() != 1 || bytes.limit() != 4) throw new RuntimeException("Buffer range changed");
        bytes.limit(5);
        if (bytes.get(0) != 10 || bytes.get(1) != 7 || bytes.get(2) != 0 || bytes.get(3) != -1 || bytes.get(4) != 20) {
            throw new RuntimeException("Native slice copy-back failed");
        }
        ByteBuffer first = api.sampleBytes(129);
        ByteBuffer second = api.sampleBytes(3);
        if (first.remaining() != 3 || first.get(0) != -127 || first.get(1) != 0 || first.get(2) != -1
                || second.get(0) != 3 || api.sampleBytes(0).remaining() != 0) {
            throw new RuntimeException("Native buffer return or independent result ownership failed");
        }
    }

    private static void verifyBoundedWrite(TestLib api) {
        ByteBuffer bytes = ByteBuffer.wrap(new byte[]{99, 8, 8, 8, 98});
        bytes.position(1);
        bytes.limit(4);
        api.fill(bytes);
        if (bytes.position() != 1 || bytes.limit() != 4) {
            throw new RuntimeException("Native fill changed the buffer range");
        }
        bytes.limit(5);
        if (bytes.get(0) != 99 || bytes.get(1) != 1 || bytes.get(2) != 0 || bytes.get(3) != -1 || bytes.get(4) != 98) {
            throw new RuntimeException("Native fill wrote outside the slice or returned the wrong bytes");
        }
        expectRejectedWrite(api, bytes.asReadOnlyBuffer(), "read-only buffer");
        bytes.position(3);
        expectRejectedWrite(api, bytes, "buffer with fewer than three remaining bytes");
    }

    private static void expectRejectedWrite(TestLib api, ByteBuffer buffer, String description) {
        try {
            api.fill(buffer);
        } catch (JParserException expected) {
            return;
        }
        throw new RuntimeException("Native fill accepted a " + description);
    }
}
