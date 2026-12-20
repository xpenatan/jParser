package demo.game.scenarios;

import com.github.xpenatan.jparser.api.JParserException;
import demo.testlib.CallbackClassImpl;
import demo.testlib.CallbackClassManualImpl;
import demo.testlib.CallbackDriver;
import demo.testlib.CallbackExceptionManualImpl;
import demo.testlib.DefaultCallbackClass;
import demo.testlib.TestBase;
import demo.testlib.TestDerived;
import demo.testlib.TestEnumLib;
import demo.testlib.TestLib;

public final class NamedCallbacks {
    public static void verify(TestLib api) {
        TestDerived child = api.createTestDerived(10);
        try {
            DefaultCallbackClass defaults = api.createDefaultCallbackClass();
            try {
                Receiver first = new Receiver(api, child);
                Receiver second = new Receiver(api, child);
                check(api.dispatch(first, child) == 30, "three-method dispatch");
                first.verifyCalls(3);
                check(api.dispatchAll(first, child) == 30, "full dispatch");
                first.verifyCalls(12);
                check(api.dispatchManual(second, child) == 30, "manual dispatch");
                second.verifyCalls(5);
                check(defaults.addInt(6, 7) == 13, "native callback base method");
                check(api.dispatchDefault() == 48, "native defaults");
                check(api.dispatchPartial((a, b) -> a * b) == 218, "partial override");
                verifyProvider(api, child);
                verifyRetained(api, child, first, second);
                verifyFailure(api);
            } finally {
                defaults.dispose();
            }
        } finally {
            child.dispose();
        }
    }

    private static void verifyProvider(TestLib api, TestDerived child) {
        // The caller owns the original object throughout the native call.
        check(api.dispatchProvider(request -> child, child) == 20, "provider identity and virtual call");
        try {
            api.dispatchProvider(request -> request, child);
            throw new RuntimeException("Temporary callback borrow escaped");
        } catch (JParserException expected) {}
        TestDerived other = api.createTestDerived(10);
        try {
            check(api.dispatchProvider(request -> other, child) == -1, "provider pointer mismatch");
            other.dispose();
            try {
                api.dispatchProvider(request -> other, child);
                throw new RuntimeException("Closed provider object accepted");
            } catch (JParserException expected) {}
        } finally {
            other.dispose();
        }
        check(child.score() == 20, "borrowed provider result was released");
    }

    private static void verifyFailure(TestLib api) {
        CallbackExceptionManualImpl callback = input -> {
            if (input < 0) throw new IllegalArgumentException("controlled callback failure");
            return input + 1;
        };
        try {
            api.dispatchException(callback, -1);
            throw new RuntimeException("Missing callback exception");
        } catch (JParserException expected) {}
        check(api.dispatchException(callback, 7) == 8, "callback exception recovery");
    }

    private static void verifyRetained(TestLib api, TestBase child, Receiver first, Receiver second) {
        int before = api.activeRegistrations();
        CallbackDriver driver = api.createCallbackDriver();
        try {
            driver.setPrimary(first);
            check(api.activeRegistrations() == before + 1, "registration");
            first.active = driver;
            check(driver.dispatchRetained(child) == 30, "retained dispatch");
            first.active = null;
            first.verifyCalls(3);
            second.verifyCalls(0);
            driver.setPrimary(second);
            check(api.activeRegistrations() == before + 1, "callback replacement");
            check(driver.dispatchRetained(child) == 30, "replacement dispatch");
            second.verifyCalls(3);
            first.verifyCalls(0);
            driver.setPrimary(null);
            check(api.activeRegistrations() == before, "unregistration");
            try {
                driver.dispatchRetained(child);
                throw new RuntimeException("Empty callback accepted");
            } catch (JParserException expected) {}
            driver.setPrimary(first);
        } finally {
            driver.dispose();
        }
        check(api.activeRegistrations() == before, "registration survived driver disposal");
    }

    public static java.util.function.IntSupplier benchmark(TestLib api, TestDerived child) {
        Receiver receiver = new Receiver(api, child);
        return () -> {
            int result = api.dispatch(receiver, child);
            receiver.verifyCalls(3);
            return result;
        };
    }

    private static final class Receiver implements CallbackClassImpl, CallbackClassManualImpl {
        private final TestLib api;
        private final long address;
        private int calls;
        private TestBase captured;
        private CallbackDriver active;

        Receiver(TestLib api, TestBase expected) {
            this.api = api;
            address = api.getPointer(expected);
        }

        void verifyCalls(int count) {
            check(calls == count, "callback count");
            check(captured == null || !captured.jParserAlive(), "escaped callback borrow");
            calls = 0;
        }

        @Override public void onVoidCallback(TestBase value, TestBase other) {
            check(++calls == 1 && other == null && value.score() == 20 && api.getPointer(value) == address, "object callback");
            captured = value;
        }

        @Override public boolean onBoolCallback(boolean value) {
            check(++calls == 2 && !value && !captured.jParserAlive(), "boolean callback");
            return !value;
        }

        @Override public int onIntCallback(int a, int b) {
            check(++calls == 3 && a == 10 && b == 20, "integer callback");
            if (active != null) {
                try {
                    active.close();
                    throw new RuntimeException("Active callback owner closed");
                } catch (JParserException expected) {}
                try {
                    active.setPrimary(null);
                    throw new RuntimeException("Unregistered active callback");
                } catch (JParserException expected) {}
            }
            return a + b;
        }

        @Override public float onFloatCallback(float a, float b) {
            check(++calls == 4 && a == 6.5f && b == 2, "float callback");
            return a - b;
        }

        @Override public void onStringCallback(String text) {
            check(++calls == 5 && "Caf\u00e9".equals(text), "C string callback");
        }

        @Override public void onStdStringCallback(String text) {
            check(++calls == 6 && "x\u0000\u03b2".equals(text), "native string callback");
        }

        @Override public int onUnsignedIntCallback(int bits) {
            check(++calls == 7 && bits == 0xfedcba98, "unsigned int callback");
            return bits + 3;
        }

        @Override public short onUnsignedShortCallback(short bits) {
            check(++calls == 8 && bits == (short) 0x8123, "unsigned short callback");
            return (short) (bits + 5);
        }

        @Override public void onEnumParamCallback(TestEnumLib mode) {
            check(++calls == 9 && mode == TestEnumLib.TEST_SECOND, "enum callback parameter");
        }

        @Override public TestEnumLib onEnumReturnCallback(TestEnumLib mode) {
            check(++calls == 10 && mode == TestEnumLib.TEST_FIRST, "enum callback return");
            return TestEnumLib.TEST_DEFAULT;
        }

        @Override public void onAnyCallback_1(long pointer) {
            check(++calls == 11 && pointer == address, "first opaque callback");
        }

        @Override public void onAnyCallback_2(long pointer, int offset) {
            check(++calls == 12 && pointer == address && offset == 17, "second opaque callback");
        }
    }

    private static void check(boolean valid, String reason) {
        if (!valid) throw new IllegalStateException(reason);
    }

    private NamedCallbacks() {}
}
