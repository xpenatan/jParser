#include "testlib/TestLib.hpp"
#include <stdexcept>

int32_t MethodTest::requirePositive() const {
#if TESTLIB_ENABLE_VALIDATION
    if (current_ <= 0) throw std::domain_error("expected a positive testlib");
#endif
    return current_;
}
