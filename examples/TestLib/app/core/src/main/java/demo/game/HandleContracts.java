package demo.game;

import demo.testlib.MethodTest;
import demo.testlib.TestLib;

final class HandleContracts {
    private HandleContracts() {
    }

    static void verifyClosedHandle(TestLib api) {
        MethodTest instance = api.createMethodTest(1);
        instance.close();
        instance.close();
        try {
            instance.value();
        } catch (IllegalStateException expected) {
            return;
        }
        throw new IllegalStateException("A closed MethodTest reached native code");
    }

    static void verifyOverflow(TestLib api) {
        try (MethodTest maximum = api.createMethodTest(Integer.MAX_VALUE)) {
            try {
                maximum.add(1);
            } catch (IllegalStateException expected) {
                if (maximum.value() != Integer.MAX_VALUE) {
                    throw new IllegalStateException("Overflow changed MethodTest");
                }
                return;
            }
            throw new IllegalStateException("Expected a native overflow status");
        }
    }

}
