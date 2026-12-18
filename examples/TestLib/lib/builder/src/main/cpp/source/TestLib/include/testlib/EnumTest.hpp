#pragma once
#include "TestMode.hpp"

struct EnumTest {
    explicit EnumTest(TestMode initial) : mode(initial) {}

    TestMode mode;
    TestEnumLib globalMode = TEST_FIRST;
    const TestEnumWithinClass classMode = TestEnumClass::e_val;

    static int32_t globalValue(TestEnumLib value) { return static_cast<int32_t>(value); }
    static int32_t classValue(TestEnumWithinClass value) { return static_cast<int32_t>(value); }
    static int32_t scopedValue(TestEnumClassWithinClass value) { return static_cast<int32_t>(value); }
    static int32_t namespaceValue(TestEnumInNamespace value) { return static_cast<int32_t>(value); }
    static TestEnumLib echoGlobal(TestEnumLib value) { return value; }
    TestEnumClassWithinClass echoScoped(TestEnumClassWithinClass value) const { return value; }
    TestEnumInNamespace echoNamespace(TestEnumInNamespace value) const { return value; }
    void skipMethod() {}

    int32_t currentNativeValue() const { return static_cast<int32_t>(mode); }
    static int32_t nativeValue(TestMode value) { return static_cast<int32_t>(value); }
    static TestMode modeForValue(int32_t value) { return static_cast<TestMode>(value); }
};
