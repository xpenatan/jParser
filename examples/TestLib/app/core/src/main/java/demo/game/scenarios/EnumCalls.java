package demo.game.scenarios;

import demo.testlib.CallbackTest;
import demo.testlib.EnumTest;
import demo.testlib.MethodTest;
import demo.testlib.TestLib;
import demo.testlib.TestMode;
import demo.testlib.TestEnumLib;
import demo.testlib.TestEnumClassWithinClass;
import demo.testlib.TestEnumInNamespace;
import demo.testlib.core.enums.TestEnumWithinClass;

public final class EnumCalls {
    public static void verify(TestLib api) {
        verifyMapping(api, TestMode.Disabled, -9);
        verifyMapping(api, TestMode.Reading, 27);
        verifyMapping(api, TestMode.Writing, 94);
        verifyUnknownNativeValue(api);

        try (EnumTest state = api.createEnumTest(TestMode.Disabled);
             MethodTest methods = api.createMethodTest();
             CallbackTest callbacks = api.createCallbackTest()) {
            verifyScopes(api, state);
            check(state.getMode() == TestMode.Disabled && state.currentNativeValue() == -9, "constructor");
            state.setMode(TestMode.Writing);
            check(state.getMode() == TestMode.Writing && state.currentNativeValue() == 94, "attribute");
            check(methods.changeMode(TestMode.Reading) == TestMode.Writing, "instance method");
            check(methods.changeMode(TestMode.Writing) == TestMode.Disabled, "instance fallback");
            callbacks.setModeCallback(EnumCalls::nextMode);
            check(callbacks.callMode(TestMode.Disabled) == TestMode.Reading, "callback Disabled");
            check(callbacks.callMode(TestMode.Reading) == TestMode.Writing, "callback Reading");
            check(callbacks.callMode(TestMode.Writing) == TestMode.Disabled, "callback Writing");
        }
    }

    private static void verifyScopes(TestLib api, EnumTest state) {
        check(api.globalValue(TestEnumLib.TEST_DEFAULT) == 1 && api.globalValue(TestEnumLib.TEST_FIRST) == 2 &&
                api.globalValue(TestEnumLib.TEST_SECOND) == 4, "global native enum values");
        check(state.getGlobalMode() == TestEnumLib.TEST_FIRST, "global enum field");
        state.setGlobalMode(TestEnumLib.TEST_SECOND);
        check(api.echoGlobal(state.getGlobalMode()) == TestEnumLib.TEST_SECOND, "global enum round trip");
        check(state.getClassMode() == TestEnumWithinClass.e_val_renamed && api.classValue(state.getClassMode()) == 34,
                "class member and Java rename");
        var scoped = TestEnumClassWithinClass.testEnum;
        check(api.scopedValue(scoped) == 35 && state.echoScoped(scoped) == scoped, "nested scoped enum");
        var namespace = TestEnumInNamespace.e_namespace_val;
        check(api.namespaceValue(namespace) == 78 && state.echoNamespace(namespace) == namespace, "namespace enum");
        try {
            TestEnumLib.fromWire(3);
            throw new RuntimeException("accepted invalid enum ordinal");
        } catch (IllegalArgumentException expected) {
            check(TestEnumLib.fromWire(2) == TestEnumLib.TEST_SECOND, "valid wire ordinal after failure");
        }
    }

    private static void verifyMapping(TestLib api, TestMode mode, int nativeValue) {
        check(api.nativeValue(mode) == nativeValue, "Java enum argument to C++ integer");
        check(api.modeForValue(nativeValue) == mode, "C++ integer to Java enum result");
    }

    private static void verifyUnknownNativeValue(TestLib api) {
        try {
            api.modeForValue(1234);
        } catch (IllegalStateException expected) {
            check(api.modeForValue(27) == TestMode.Reading, "valid result after rejected native value");
            return;
        }
        throw new IllegalStateException("Accepted an undeclared C++ enum value");
    }

    private static TestMode nextMode(TestMode mode) {
        if (mode == TestMode.Disabled) return TestMode.Reading;
        if (mode == TestMode.Reading) return TestMode.Writing;
        if (mode == TestMode.Writing) return TestMode.Disabled;
        throw new IllegalStateException("Unexpected callback enum");
    }

    private static void check(boolean passed, String scenario) {
        if (!passed) throw new IllegalStateException("Enum binding failed: " + scenario);
    }

    private EnumCalls() {}
}
