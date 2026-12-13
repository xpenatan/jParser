#pragma once
#include "MethodTest.hpp"
#include "EvaluationListener.hpp"
#include <functional>
#include <vector>

class CallbackTest {
public:
    static int32_t evaluate(int32_t input, CallbackArgument<int32_t(int32_t, int32_t)> evaluate,
                            CallbackArgument<bool(bool)> accept) {
        testlib::JavaEvaluationListener listener(std::move(evaluate.function), std::move(accept.function));
        return testlib::runEvaluation(input, listener);
    }
    void signalOnce(CallbackArgument<void()> signal) { if (signal.function) signal.function(); }

    void setArrayCallback(CallbackArgument<std::vector<int32_t>(std::vector<int32_t>)> callback) { arrayCallback = std::move(callback.function); }
    std::vector<int32_t> callArray() { return arrayCallback({-17, 12345}); }

    void setReferenceCallback(CallbackArgument<void(ValueView&, ValueView*)> callback) { referenceCallback = std::move(callback.function); }
    void callReference(ValueView* value) { referenceCallback(*value, nullptr); }

    void setModeCallback(CallbackArgument<TestMode(TestMode)> callback) { modeCallback = std::move(callback.function); }
    TestMode callMode(TestMode mode) { return modeCallback(mode); }

    void setPointerCallback(CallbackArgument<void*(void*, int32_t)> callback) { pointerCallback = std::move(callback.function); }
    void* callPointer(void* token) { return pointerCallback(token, -11); }

    void setSignalCallback(CallbackArgument<void()> callback) { signalCallback = std::move(callback.function); }
    void callSignal() { return signalCallback(); }

    void setBooleanCallback(CallbackArgument<bool(bool)> callback) { booleanCallback = std::move(callback.function); }
    bool callBoolean() { return booleanCallback(false); }

    void setByteCallback(CallbackArgument<int8_t(uint8_t)> callback) { byteCallback = std::move(callback.function); }
    int8_t callByte() { return byteCallback(0x82); }

    void setShortCallback(CallbackArgument<uint16_t(int16_t)> callback) { shortCallback = std::move(callback.function); }
    uint16_t callShort() { return shortCallback(-30000); }

    void setIntCallback(CallbackArgument<int32_t(int32_t, int32_t)> callback) { intCallback = std::move(callback.function); }
    int32_t callInt(int32_t left, int32_t right) { return intCallback(left, right); }

    void setWideCallback(CallbackArgument<uint64_t(int64_t, uint64_t)> callback) { wideCallback = std::move(callback.function); }
    uint64_t callWide() { return wideCallback(-7, UINT64_C(0xf123456789abcdef)); }

    void setFloatCallback(CallbackArgument<float(float, float)> callback) { floatCallback = std::move(callback.function); }
    float callFloat() { return floatCallback(1.5f, -0.25f); }

    void setDoubleCallback(CallbackArgument<double(double, uint32_t)> callback) { doubleCallback = std::move(callback.function); }
    double callDouble() { return doubleCallback(-0.125, 0xfedcba98u); }

    void setTextCallback(CallbackArgument<std::string(std::string)> callback) { textCallback = std::move(callback.function); }
    std::string callText() { return textCallback(std::string("x\0y", 3)); }

    void setBytesCallback(CallbackArgument<std::vector<uint8_t>(std::vector<uint8_t>)> callback) { bytesCallback = std::move(callback.function); }
    std::vector<uint8_t> callBytes() { return bytesCallback({255, 0, 1}); }

    void setObjectCallback(CallbackArgument<int32_t(ValueView*)> callback) { objectCallback = std::move(callback.function); }
    int32_t callObject(ValueView* value) { return objectCallback(value); }

private:
    std::function<void(ValueView&, ValueView*)> referenceCallback;
    std::function<std::vector<int32_t>(std::vector<int32_t>)> arrayCallback;
    std::function<TestMode(TestMode)> modeCallback;
    std::function<void*(void*, int32_t)> pointerCallback;
    std::function<void()> signalCallback;
    std::function<bool(bool)> booleanCallback;
    std::function<int8_t(uint8_t)> byteCallback;
    std::function<uint16_t(int16_t)> shortCallback;
    std::function<int32_t(int32_t, int32_t)> intCallback;
    std::function<uint64_t(int64_t, uint64_t)> wideCallback;
    std::function<float(float, float)> floatCallback;
    std::function<double(double, uint32_t)> doubleCallback;
    std::function<std::string(std::string)> textCallback;
    std::function<std::vector<uint8_t>(std::vector<uint8_t>)> bytesCallback;
    std::function<int32_t(ValueView*)> objectCallback;
};
