package demo.game.scenarios;

import com.github.xpenatan.jparser.api.JParserException;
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

        EnumTest state = api.createEnumTest(TestMode.Disabled);
        try {
            MethodTest methods = api.createMethodTest();
            try {
                CallbackTest callbacks = api.createCallbackTest();
                try {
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
                } finally {
                    callbacks.dispose();
                }
            } finally {
                methods.dispose();
            }
        } finally {
            state.dispose();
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
        state.setGlobalMode(TestEnumLib.TEST_FIRST.or(TestEnumLib.TEST_SECOND));
        check(state.getGlobalMode() == TestEnumLib.CUSTOM && state.getGlobalMode().getValue() == 6, "native flag mask");
        check(state.getGlobalMode().contains(TestEnumLib.TEST_SECOND), "flag membership");
        check(state.getGlobalMode().and(TestEnumLib.TEST_FIRST).isEqual(TestEnumLib.TEST_FIRST), "flag intersection");
        check(TestEnumLib.fromValue(0) == TestEnumLib.CUSTOM && TestEnumLib.CUSTOM.getValue() == 0, "custom zero");
        check(TestEnumLib.fromValue(4) == TestEnumLib.TEST_SECOND, "known value");
        try {
            TestEnumLib.TEST_FIRST.setValue(5);
            throw new RuntimeException("Changed a named constant");
        } catch (JParserException expected) {
            check(TestEnumLib.TEST_FIRST.getValue() == 2, "immutable named constant");
        }
    }

    private static void verifyMapping(TestLib api, TestMode mode, int nativeValue) {
        check(mode.getValue() == nativeValue && TestMode.fromValue(nativeValue) == mode, "cached native enum value");
        check(api.nativeValue(mode) == nativeValue, "Java enum argument to C++ integer");
        check(api.modeForValue(nativeValue) == mode, "C++ integer to Java enum result");
    }

    private static void verifyUnknownNativeValue(TestLib api) {
        check(api.modeForValue(1234) == TestMode.CUSTOM && TestMode.CUSTOM.getValue() == 1234, "custom result");
        check(api.nativeValue(TestMode.CUSTOM.setValue(1000)) == 1000, "custom argument");
        check(TestEnumLib.fromValue(3).isNotEqual(TestEnumLib.TEST_FIRST), "custom comparison");
        check(TestMode.CUSTOM.getValue() == 1000, "separate custom values per enum");
        check(api.modeForValue(27) == TestMode.Reading, "known result after custom value");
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
