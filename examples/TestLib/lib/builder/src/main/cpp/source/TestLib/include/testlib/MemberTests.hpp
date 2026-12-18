#pragma once
#include <array>
#include <cstdint>
#include <stdexcept>
#include <vector>

struct SampleValue {
    inline static int32_t live = 0;
    static int32_t liveSamples() { return live; }
    int32_t number;
    int32_t initial;
    inline static double scale = 1.0;
    SampleValue() : SampleValue(0) {}
    SampleValue(int32_t a, int32_t b = 7) : number(a + b), initial(a) { ++live; }
    SampleValue(const SampleValue& other) : number(other.number), initial(other.initial) { ++live; }
    SampleValue& operator=(const SampleValue&) = default;
    ~SampleValue() { --live; }
    int32_t adjusted(int32_t offset = -4) const { return number + offset; }
    static int32_t multiply(int32_t value, int32_t factor = 3) { return value * factor; }
    SampleValue operator-(const SampleValue& other) const { return SampleValue(number - other.number, 0); }
    SampleValue operator*(const SampleValue& other) const { return SampleValue(number * other.number, 0); }
    SampleValue operator/(const SampleValue& other) const { return SampleValue(number / other.number, 0); }
    SampleValue& operator-=(const SampleValue& other) { number -= other.number; return *this; }
    SampleValue& operator*=(const SampleValue& other) { number *= other.number; return *this; }
    SampleValue& operator/=(const SampleValue& other) { number /= other.number; return *this; }
    SampleValue operator+(const SampleValue& other) const { return SampleValue(number + other.number, 0); }
    SampleValue& operator+=(const SampleValue& other) { number += other.number; return *this; }
};

struct SampleValues {
    virtual ~SampleValues() = default;
    std::array<SampleValue, 2> values{SampleValue(0), SampleValue(1)};
    SampleValue& operator[](int32_t index) { return values.at(index); }
    void store(int32_t index, SampleValue value) { values.at(index).number = value.number; }
    static int32_t sumObjects(const std::vector<SampleValue*>& values) {
        int32_t sum = 0;
        for (auto* value : values) if (value != nullptr) sum += value->number;
        return sum;
    }
    static int32_t readBoth(const SampleValue& left, const SampleValue& right) { return left.number - right.number; }
};
