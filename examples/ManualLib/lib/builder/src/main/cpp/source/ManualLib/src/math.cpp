#include <math/math.h>

extern "C" int32_t jp_manual_v1_packed_version(void) { return 0x00020304; }

extern "C" int64_t jp_manual_v1_echo_bits(int64_t value) { return value; }
