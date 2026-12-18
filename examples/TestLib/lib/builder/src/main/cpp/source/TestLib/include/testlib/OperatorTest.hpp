#pragma once
#include <cstdint>
#include "InheritanceTest.hpp"

namespace MathOps {
class Operand {
    int32_t number;
public:
    int32_t slots[2] = {4, 8};
    explicit Operand(int32_t initial) : number(initial) {}
    virtual ~Operand() = default;
    int32_t read() const { return number; }
    int32_t scaled(int32_t multiplier = 3) const { return number * multiplier; }

    int32_t operator+(int32_t rhs) const { return number + rhs; }
    int32_t operator-(int32_t rhs) const { return number - rhs; }
    int32_t operator*(int32_t rhs) const { return number * rhs; }
    int32_t operator/(int32_t rhs) const { return number / rhs; }
    int32_t operator%(int32_t rhs) const { return number % rhs; }
    int32_t operator=(int32_t rhs) { return number = rhs; }
    int32_t operator+=(int32_t rhs) { return number += rhs; }
    int32_t operator-=(int32_t rhs) { return number -= rhs; }
    int32_t operator*=(int32_t rhs) { return number *= rhs; }
    int32_t operator/=(int32_t rhs) { return number /= rhs; }
    int32_t operator%=(int32_t rhs) { return number %= rhs; }
    int32_t operator&(int32_t rhs) const { return number & rhs; }
    int32_t operator|(int32_t rhs) const { return number | rhs; }
    int32_t operator^(int32_t rhs) const { return number ^ rhs; }
    int32_t operator<<(int32_t rhs) const { return number << rhs; }
    int32_t operator>>(int32_t rhs) const { return number >> rhs; }
    int32_t operator&=(int32_t rhs) { return number &= rhs; }
    int32_t operator|=(int32_t rhs) { return number |= rhs; }
    int32_t operator^=(int32_t rhs) { return number ^= rhs; }
    int32_t operator<<=(int32_t rhs) { return number <<= rhs; }
    int32_t operator>>=(int32_t rhs) { return number >>= rhs; }
    bool operator==(int32_t rhs) const { return number == rhs; }
    bool operator!=(int32_t rhs) const { return number != rhs; }
    bool operator<(int32_t rhs) const { return number < rhs; }
    bool operator>(int32_t rhs) const { return number > rhs; }
    bool operator<=(int32_t rhs) const { return number <= rhs; }
    bool operator>=(int32_t rhs) const { return number >= rhs; }
    bool operator&&(int32_t rhs) const { return number && rhs; }
    bool operator||(int32_t rhs) const { return number || rhs; }
#if __cplusplus >= 202002L || (defined(_MSVC_LANG) && _MSVC_LANG >= 202002L)
    int32_t operator<=>(int32_t rhs) const { return (number > rhs) - (number < rhs); }
#endif
    int32_t operator[](int32_t rhs) const { return number + rhs; }
};
}

struct Geometry {
    struct NestedOperand : public MathOps::Operand {
        explicit NestedOperand(int32_t initial) : Operand(initial) {}
    };
};

struct TestGrandchild : public TestDerived {
    explicit TestGrandchild(int32_t initial) : TestDerived(initial) {}
};
