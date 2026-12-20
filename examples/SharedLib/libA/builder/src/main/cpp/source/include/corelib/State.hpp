#pragma once
#include <cstdint>
#include <vector>
class State {
    std::vector<uint8_t> storage{1, 2, 3, 4, 5, 6, 7, 8};
public:
    void* data() { return storage.data(); }
    int32_t byteCount() const { return static_cast<int32_t>(storage.size()); }
    int32_t readByte(int32_t index) const { return storage.at(index); }
    void resizeBytes(int32_t size) { storage.resize(size); }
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
