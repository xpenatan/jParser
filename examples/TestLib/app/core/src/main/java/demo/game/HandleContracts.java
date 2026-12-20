package demo.game;

import com.github.xpenatan.jparser.api.JParserException;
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
        } catch (JParserException expected) {
            return;
        }
        throw new IllegalStateException("A closed MethodTest reached native code");
    }

    static void verifyOverflow(TestLib api) {
        MethodTest maximum = api.createMethodTest(Integer.MAX_VALUE);
        try {
            try {
                maximum.add(1);
            } catch (JParserException expected) {
                if (maximum.value() != Integer.MAX_VALUE) {
                    throw new IllegalStateException("Overflow changed MethodTest");
                }
                return;
            }
            throw new IllegalStateException("Expected a native overflow status");
        } finally {
            maximum.dispose();
        }
    }

}
