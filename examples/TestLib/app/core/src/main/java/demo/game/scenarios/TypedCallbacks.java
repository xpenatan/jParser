package demo.game.scenarios;

import com.github.xpenatan.jparser.api.JParserException;
import demo.testlib.CallbackTest;
import demo.testlib.MethodTest;
import demo.testlib.TestLib;
import demo.testlib.ValueView;
import java.nio.ByteBuffer;

public final class TypedCallbacks {
    public static void verify(TestLib api) {
        CallbackTest callbacks = api.createCallbackTest();
        try {
            MethodTest value = api.createMethodTest(-27);
            try {
                verifyScopedCalls(api, callbacks);
                verifyScalars(callbacks);
                verifyTransfers(callbacks);
                verifyObjectScope(callbacks, value);
                callbacks.setPointerCallback((token, offset) -> value.isToken(token) && offset == -11 ? token : 0L);
                check(value.isToken(callbacks.callPointer(value.identityToken())), "opaque pointer callback");
                verifyNestedAndFailedCalls(callbacks);
            } finally {
                value.dispose();
            }
        } finally {
            callbacks.dispose();
        }
    }

    private static void verifyScopedCalls(TestLib api, CallbackTest callbacks) {
        int[] signals = {0};
        callbacks.signalOnce(() -> signals[0]++);
        callbacks.signalOnce(null);
        check(signals[0] == 1, "scoped void callback");
        check(api.evaluate(15, (left, right) -> left * right, value -> value) == -45, "two scoped callbacks");
        check(api.evaluate(5, null, null) == 0, "absent scoped callbacks");
        try {
            api.evaluate(1, (left, right) -> { throw new IllegalArgumentException("expected"); }, value -> value);
            throw new RuntimeException("Scoped callback failure was lost");
        } catch (JParserException expected) {
            check(api.evaluate(-2, (left, right) -> left - right, value -> !value) == 1, "scoped callback recovery");
        }
    }

    private static void verifyScalars(CallbackTest callbacks) {
        int[] signals = {0};
        callbacks.setSignalCallback(() -> signals[0]++);
        callbacks.callSignal();
        check(signals[0] == 1, "void callback");
        callbacks.setBooleanCallback(value -> !value);
        check(callbacks.callBoolean(), "boolean callback");
        callbacks.setByteCallback(bits -> (byte) (bits ^ 3));
        check(callbacks.callByte() == (byte) 0x81, "octet argument and byte result");
        callbacks.setShortCallback(value -> (short) (value - 123));
        check(callbacks.callShort() == -30123, "short argument and unsigned result");
        callbacks.setWideCallback((value, bits) -> bits + value);
        check(callbacks.callWide() == 0xf123456789abcde8L, "64-bit callback precision");
        callbacks.setFloatCallback((left, right) -> left - right);
        check(callbacks.callFloat() == 1.75f, "float callback");
        callbacks.setDoubleCallback((value, bits) -> bits == 0xfedcba98 ? value / 2 : 0);
        check(callbacks.callDouble() == -0.0625, "double and unsigned int callback");
    }

    private static void verifyTransfers(CallbackTest callbacks) {
        callbacks.setTextCallback(text -> text + "\u03b2");
        check("x\u0000y\u03b2".equals(callbacks.callText()), "UTF-8 callback argument and return");
        callbacks.setArrayCallback(values -> new int[]{values[1] + values[0], values[0]});
        int[] returned = callbacks.callArray();
        check(returned.length == 2 && returned[0] == 12328 && returned[1] == -17, "array callback");
        callbacks.setBytesCallback(bytes -> ByteBuffer.wrap(new byte[]{bytes.get(2), bytes.get(0), bytes.get(1)}));
        ByteBuffer bytes = callbacks.callBytes();
        check(bytes.remaining() == 3 && bytes.get(0) == 1 && bytes.get(1) == -1 && bytes.get(2) == 0, "buffer callback");
    }

    private static void verifyObjectScope(CallbackTest callbacks, MethodTest source) {
        ValueView[] captured = new ValueView[1];
        int[] seen = {0};
        callbacks.setReferenceCallback((view, other) -> {
            if (other != null || view.read() != -27) throw new IllegalStateException("Reference callback argument");
            seen[0]++;
        });
        callbacks.callReference(source.view());
        check(seen[0] == 1, "void callback with object reference and null pointer");
        callbacks.setObjectCallback(view -> {
            captured[0] = view;
            return view.read();
        });
        check(callbacks.callObject(source.view()) == -27, "borrowed object passed to a callback");
        check(!captured[0].jParserAlive() && source.view().read() == -27, "callback borrow lifetime");
    }

    private static void verifyNestedAndFailedCalls(CallbackTest callbacks) {
        callbacks.setIntCallback((left, right) -> left == 0 ? right : left + callbacks.callInt(0, right * 2));
        check(callbacks.callInt(3, 7) == 17, "nested callback frames");
        callbacks.setSignalCallback(() -> {
            try {
                callbacks.setIntCallback(null);
                throw new RuntimeException("Removed an outer callback while it was running");
            } catch (JParserException expected) {
                // Both registrations must remain usable after the nested call.
            }
            try {
                callbacks.close();
                throw new RuntimeException("Closed a callback owner inside its native invocation");
            } catch (JParserException expected) {
                check(callbacks.jParserAlive(), "callback owner after refused close");
            }
        });
        callbacks.setIntCallback((left, right) -> { callbacks.callSignal(); return left + right; });
        check(callbacks.callInt(3, 7) == 10 && callbacks.callBoolean(), "nested callback registration lifetime");
        callbacks.setIntCallback((left, right) -> { throw new IllegalArgumentException("expected"); });
        try {
            callbacks.callInt(2, 9);
            throw new RuntimeException("Lost callback exception");
        } catch (JParserException expected) {
            callbacks.setIntCallback((left, right) -> left - right);
        }
        check(callbacks.callInt(2, 9) == -7, "callback recovery");
    }

    private static void check(boolean success, String signature) {
        if (!success) throw new IllegalStateException(signature);
    }

    private TypedCallbacks() {}
}
