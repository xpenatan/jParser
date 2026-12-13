#pragma once
#include "TestMode.hpp"

struct EnumTest {
    explicit EnumTest(TestMode initial) : mode(initial) {}

    TestMode mode;

    int32_t currentNativeValue() const { return static_cast<int32_t>(mode); }
    static int32_t nativeValue(TestMode value) { return static_cast<int32_t>(value); }
    static TestMode modeForValue(int32_t value) { return static_cast<TestMode>(value); }
};
