#pragma once
#include <cstdint>
class State {
public:
    explicit State(int32_t value) : number(value) { currentState = this; }
    ~State() { if (currentState == this) currentState = nullptr; }
    void set(int32_t value) { number = value; }
    int32_t get() const { return number; }
    void activate() { currentState = this; }
    static int64_t current() { return reinterpret_cast<intptr_t>(currentState); }
private:
    int32_t number;
    static State* currentState;
};
