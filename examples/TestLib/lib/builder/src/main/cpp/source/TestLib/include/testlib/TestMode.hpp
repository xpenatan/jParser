#pragma once
#include <cstdint>

enum class TestMode : int32_t { Disabled = -9, Reading = 27, Writing = 94 };

enum TestEnumLib : int32_t { TEST_DEFAULT = 1, TEST_FIRST = 2, TEST_SECOND = 4 };

struct TestEnumClass {
    enum TestEnumWithinClass { e_val = 34 };
    enum class TestEnumClassWithinClass { testEnum = 35 };
};

namespace TestEnumNamespace {
    enum TestEnumInNamespace { e_namespace_val = 78 };
}

// The Binder uses a single identifier for each enum type.
using TestEnumWithinClass = TestEnumClass::TestEnumWithinClass;
using TestEnumClassWithinClass = TestEnumClass::TestEnumClassWithinClass;
using TestEnumInNamespace = TestEnumNamespace::TestEnumInNamespace;
