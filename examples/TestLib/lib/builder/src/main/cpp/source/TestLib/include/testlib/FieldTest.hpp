#pragma once
#include "MemberTests.hpp"
#include <algorithm>
#include <string>

struct FieldTest {
    int32_t initial = 0;
    inline static const int32_t limit = 2;
    bool enabled = true;
    float ratio = 1.0f;
    double distance = 0.0;
    std::string title = "initial";
    SampleValue point{10, 0};
    SampleValue* link = nullptr;
    void* opaque = nullptr;
    void* wrapped = nullptr;
    int8_t bytes[2]{-1, 0};
    float weights[2]{1.5f, 0};
    bool flags[2]{true, false};
    SampleValue points[2]{SampleValue(3, 0), SampleValue(4, 0)};
    SampleValue* links[2]{nullptr, nullptr};
    std::string joined;

    FieldTest() = default;
    FieldTest(int32_t seed, const int32_t* ints, const float* floats, int32_t count) : initial(seed) {
        for (int32_t i = 0; i < count; ++i) initial += static_cast<int32_t>(ints[i] * floats[i]);
    }

    const SampleValue& reference() const { return point; }
    const SampleValue* constPointer() const { return &point; }
    void mutate(int32_t number) { point.number = number; enabled = !enabled; }
    const char* join(const char* prefix, int32_t value, const char* suffix) {
        joined = prefix + std::to_string(value) + suffix;
        return joined.c_str();
    }

    static void mixArrays(const int32_t* inputs, float* outputs, int32_t count) {
        for (int32_t i = 0; i < count; ++i) outputs[i] += inputs[i];
    }
    static int32_t sumPointers(SampleValue** items, int32_t count) {
        int32_t sum = 0;
        for (int32_t i = 0; i < count; ++i) if (items[i]) sum += items[i]->number;
        return sum;
    }
    static void updateBytes(uint8_t* data, int32_t count, uint8_t value) { std::fill_n(data, count, value); }
    static void updateShorts(int16_t* data, int32_t count, int16_t value) { std::fill_n(data, count, value); }
    static void updateInts(int32_t* data, int32_t count, int32_t value) { std::fill_n(data, count, value); }
    static void updateFloats(float* data, int32_t count, float value) { std::fill_n(data, count, value); }
    static void flipFlags(bool* data, int32_t count) {
        for (int32_t i = 0; i < count; ++i) data[i] = !data[i];
    }
};

struct ValueArray : SampleValues {
    SampleValue* operator[](int32_t index) { return &values.at(index); }
};
