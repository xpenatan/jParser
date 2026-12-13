#pragma once
#include <cstdint>
class Label {
public:
    explicit Label(int32_t n) : number(n) {}
    int32_t get() const { return number; }
private:
    int32_t number;
};
