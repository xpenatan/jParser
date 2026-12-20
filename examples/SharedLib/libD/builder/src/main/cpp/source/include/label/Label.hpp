#pragma once
#include <cstdint>
class Label {
public:
    static int32_t firstByte(void* data, int32_t size) {
        return size == 0 ? -1 : *static_cast<uint8_t*>(data);
    }

    explicit Label(int32_t n) : number(n) {}
    int32_t get() const { return number; }
private:
    int32_t number;
};
