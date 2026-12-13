#pragma once
#include <algorithm>
#include <cstdint>
#include <vector>

struct ArrayMethods {
    static std::vector<bool> reverseBoolean(std::vector<bool>& input) {
        std::reverse(input.begin(), input.end());
        return input;
    }

    static std::vector<uint8_t> reverseOctets(std::vector<uint8_t>& input) {
        std::reverse(input.begin(), input.end());
        return input;
    }

    static std::vector<int16_t> reverseShorts(std::vector<int16_t>& input) {
        std::reverse(input.begin(), input.end());
        return input;
    }

    static std::vector<int32_t> reverseInts(std::vector<int32_t>& input) {
        std::reverse(input.begin(), input.end());
        return input;
    }

    static std::vector<int64_t> reverseLongs(std::vector<int64_t>& input) {
        std::reverse(input.begin(), input.end());
        return input;
    }

    static std::vector<float> reverseFloats(std::vector<float>& input) {
        std::reverse(input.begin(), input.end());
        return input;
    }

    static std::vector<double> reverseDoubles(std::vector<double>& input) {
        std::reverse(input.begin(), input.end());
        return input;
    }
};
