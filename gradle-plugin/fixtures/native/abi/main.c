#include <testlib/abi.h>
#include <limits.h>
#include <stdio.h>

int main(void) {
    uint64_t testlib = jp_testlib_v1_methodtest_create_pI(40);
    if (!testlib || jp_testlib_v1_methodtest_add(testlib, 2) != 0 || jp_testlib_v1_methodtest_value(testlib) != 42) return 1;
    if (jp_testlib_v1_methodtest_add(testlib, INT32_MAX) == 0 || jp_testlib_v1_methodtest_value(testlib) != 42) return 2;
    jp_testlib_v1_methodtest_destroy(testlib);
    puts("42");
    return 0;
}
