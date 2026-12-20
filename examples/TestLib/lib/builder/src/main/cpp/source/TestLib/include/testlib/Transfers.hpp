#pragma once
#include <algorithm>
#include <atomic>
#include <memory>
#include <stdexcept>
#include <cstdint>
#include <string>
#include <vector>

class TextProbe {
    inline static std::atomic<int32_t> live{0};
    std::unique_ptr<char[]> owned;
    std::vector<uint8_t> storage{1, 2, 3, 4, 5, 6, 7, 8};
public:
    void* data() { return storage.data(); }
    int32_t byteCount() const { return static_cast<int32_t>(storage.size()); }
    int32_t readByte(int32_t index) const { return storage.at(index); }
    void resizeBytes(int32_t size) { storage.resize(size); }
    TextProbe() { ++live; }
    ~TextProbe() { --live; }
    static int32_t liveTextProbes() { return live.load(); }
    const char* echoText(const char* text) const { return text; }
    void retain(char* text) { owned.reset(text); }
    const char* retained() const { return owned ? owned.get() : ""; }
    uint16_t codeUnit(uint16_t value) { return value; }
};

struct Transfers {
    static void* stamp(void* data, int32_t size) {
        if (size != 4 || !data) return nullptr;
        auto* bytes = static_cast<uint8_t*>(data);
        if (bytes[0] != 5 || bytes[3] != 8) return nullptr;
        bytes[0] = 89;
        return data;
    }

    static void paintBytes(uint8_t* data, int32_t size) {
        if (size < 3) throw std::out_of_range("three bytes required");
        data[0] = 42;
        data[size - 1] = 99;
    }

    static void paintBytes(std::vector<uint8_t>& data) {
        paintBytes(data.data(), static_cast<int32_t>(data.size()));
    }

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
