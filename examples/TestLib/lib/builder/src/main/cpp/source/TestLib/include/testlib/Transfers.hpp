#pragma once
#include <algorithm>
#include <cstdint>
#include <string>
#include <vector>

struct Transfers {
    static std::string surround(const std::string& prefix, const std::string& text) {
        return prefix + text + prefix;
    }

    static void reverseBytes(std::vector<uint8_t>& bytes) {
        std::reverse(bytes.begin(), bytes.end());
    }

    static void fill(std::vector<uint8_t>& bytes) {
        bytes.at(0) = 1;
        bytes.at(1) = 0;
        bytes.at(2) = 255;
    }

    static std::vector<uint8_t> sampleBytes(int32_t value) {
        if (value == 0) return {};
        return {static_cast<uint8_t>(value), 0, 255};
    }
};
