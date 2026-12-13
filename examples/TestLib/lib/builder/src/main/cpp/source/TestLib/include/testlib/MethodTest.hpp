#pragma once
#include <cstdint>
#include <functional>
#include <utility>
#include <string>
#include "CallbackInterfaces.hpp"
#include "SampleArray.hpp"

class ValueView {
public:
    explicit ValueView(const int32_t& value) : value_(value) {}
    int32_t read() const { return value_; }
private:
    const int32_t& value_;
};

class MethodTest {
public:
    MethodTest() : MethodTest(0) {}
    explicit MethodTest(const std::string& text) : MethodTest(static_cast<int32_t>(text.size())) {}
    static MethodTest* fromText(const std::string& text) { return new MethodTest(text); }
    explicit MethodTest(std::int32_t initial) : current_(initial), view_(current_) {}

    std::int32_t add(std::int32_t delta) noexcept;

    std::int32_t value() const noexcept { return current_; }
    void copyFrom(const MethodTest* other) { current_ = other->value(); }
    ValueView* view() { return &view_; }
    SampleArray* samples() { return &samples_; }
    int32_t requirePositive() const;
    const char* describe(const char* text, int32_t index) {
        description_ = text;
        description_ += std::to_string(current_ + index);
        return description_.c_str();
    }
    const char* describe(ValueView* other, int32_t index) {
        description_ = std::to_string(other->read() - index);
        return description_.c_str();
    }
    double mixValues(bool subtract, int8_t small, uint16_t medium, int64_t wide, float value, double scale) const {
        const double result = (current_ + small + medium - wide + value) * scale;
        return subtract ? -result : result;
    }
    TestMode changeMode(TestMode mode) { return mode == TestMode::Reading ? TestMode::Writing : TestMode::Disabled; }
    void* identityToken() { return this; }
    bool isToken(void* token) const { return token == this; }
    ValueView* findView(bool present) { return present ? &view_ : nullptr; }
    int32_t readOptional(ValueView* view) const { return view ? view->read() : -1; }
    void listen(CallbackArgument<int32_t(int32_t)> callback) { listener_ = std::move(callback.function); }
    int32_t notifyValue(int32_t number) {
        current_ = number;
        return listener_ ? listener_(number) : 0;
    }
    int32_t notifyFromWorker(int32_t number);

private:
    std::string description_;
    std::int32_t current_;
    ValueView view_;
    SampleArray samples_;
    std::function<int32_t(int32_t)> listener_;
};
