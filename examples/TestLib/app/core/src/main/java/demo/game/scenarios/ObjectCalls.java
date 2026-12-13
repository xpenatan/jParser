package demo.game.scenarios;

import demo.testlib.MethodTest;
import demo.testlib.TestLib;
import demo.testlib.ValueView;
import demo.testlib.SampleArray;

public final class ObjectCalls {
    private ObjectCalls() {
    }

    public static void verify(TestLib api) {
        try (MethodTest empty = api.createMethodTest(); MethodTest text = api.createMethodTest("X\u0000\u03b2")) {
            if (empty.value() != 0 || text.value() != 4) throw new RuntimeException("Constructor overloads or UTF-8 input failed");
            verifyArray(empty.samples());
            if (!"t7".equals(text.describe("t", 3)) || !"3".equals(empty.describe(text.view(), 1)))
                throw new RuntimeException("Instance overloads with identical wire signatures failed");
            String description = text.describe("\u03b2", 3);
            if (!"4".equals(text.describe("", 0)) || !"A7".equals(text.describe("A\u0000B", 3))
                    || !"\u03b27".equals(description))
                throw new RuntimeException("DOMString UTF-8 conversion or result copy failed");
            if (text.mixValues(true, (byte) -2, (short) 0xffff, 65530L, 0.25f, 2.0) != -14.5)
                throw new RuntimeException("Mixed-width instance call failed");
            if (empty.findView(false) != null || empty.readOptional(null) != -1 || empty.readOptional(text.findView(true)) != 4)
                throw new RuntimeException("Nullable object input or result failed");
            if (!empty.isToken(empty.identityToken()) || text.isToken(empty.identityToken()) || empty.isToken(0))
                throw new RuntimeException("Opaque object identity failed");
        }
        ValueView borrowed;
        try (MethodTest source = api.createMethodTest(-3); MethodTest destination = api.createMethodTest(22)) {
            borrowed = destination.view();
            destination.copyFrom(source);
            if (borrowed.read() != -3) throw new RuntimeException("Borrowed view did not observe the object argument");
            try {
                destination.requirePositive();
                throw new RuntimeException("Native exception was lost");
            } catch (IllegalStateException expected) {
                destination.add(8);
            }
            if (destination.requirePositive() != 5 || borrowed.read() != 5 || source.value() != -3) {
                throw new RuntimeException("Object isolation or native exception recovery failed");
            }
        }
        try {
            borrowed.read();
            throw new RuntimeException("Borrowed view outlived its owner");
        } catch (IllegalStateException expected) {
            // The owner has closed and the wrapper must reject the call.
        }
    }

    private static void verifyArray(SampleArray samples) {
        samples.resize(2);
        samples.put(0, Integer.MIN_VALUE);
        samples.put(1, 77);
        samples.resize(4);
        if (samples.size() != 4 || samples.at(0) != Integer.MIN_VALUE || samples.at(1) != 77 || samples.at(3) != 0) {
            throw new RuntimeException("Native array growth changed existing elements");
        }
        samples.resize(1);
        try {
            samples.at(1);
            throw new RuntimeException("Out-of-range array access succeeded");
        } catch (IllegalStateException expected) {
            if (samples.at(0) != Integer.MIN_VALUE) throw new RuntimeException("Array failed after a bounds error");
        }
    }
}
