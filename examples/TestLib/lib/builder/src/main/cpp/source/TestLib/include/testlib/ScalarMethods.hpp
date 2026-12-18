#pragma once
#include <cstdint>

struct ScalarMethods {
    static bool invert(bool value) { return !value; }
    static int8_t signedByte(int8_t value) { return value; }
    static uint8_t octetBits(uint8_t value) { return value; }
    static int16_t signedShort(int16_t value) { return value; }
    static uint16_t shortBits(uint16_t value) { return value; }
    static int32_t signedInt(int32_t value) { return value; }
    static uint32_t intBits(uint32_t value) { return value; }
    static int64_t signedLong(int64_t value) { return value; }
    static uint64_t longBits(uint64_t value) { return value; }
    static float single(float value) { return -value; }
    static double twice(double value) { return value * 2.0; }
    static int32_t select(int32_t value) { return value - 1; }
    static double select(double value) { return value + 0.25; }

    static double combine(int8_t small, int16_t medium, int32_t integer, int64_t wide,
                          float fraction, double precision, bool negate) {
        const double result = small - medium + integer * 3.0 - wide * 2.0 + fraction + precision;
        return negate ? -result : result;
    }
};
