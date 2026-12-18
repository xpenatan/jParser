#pragma once
#include "InheritanceTest.hpp"
#include "TestMode.hpp"
#include <stdexcept>
#include <string>

struct CallbackClassManual {
    virtual ~CallbackClassManual() = default;
    int32_t addInt(int32_t a, int32_t b) const { return a + b; }
    virtual void onVoidCallback(TestBase& value, TestBase* other) const = 0;
    virtual int32_t onIntCallback(int32_t a, int32_t b) const = 0;
    virtual float onFloatCallback(float a, float b) const = 0;
    virtual bool onBoolCallback(bool value) const = 0;
    virtual void onStringCallback(const char* text) const = 0;
};

namespace Events {
struct CallbackClass : public CallbackClassManual {
    virtual void onStdStringCallback(std::string& text) const = 0;
    virtual uint32_t onUnsignedIntCallback(uint32_t bits) = 0;
    virtual uint16_t onUnsignedShortCallback(uint16_t bits) const = 0;
    virtual void onEnumParamCallback(TestEnumLib mode) const = 0;
    virtual TestEnumLib onEnumReturnCallback(TestEnumLib mode) const = 0;
    virtual void onAnyCallback_1(void* pointer) const = 0;
    virtual void onAnyCallback_2(void* pointer, int32_t offset) const = 0;
};
}

struct DefaultCallbackClass : public Events::CallbackClass {
    void onVoidCallback(TestBase&, TestBase*) const override {}
    int32_t onIntCallback(int32_t a, int32_t b) const override { return addInt(a, b); }
    float onFloatCallback(float a, float b) const override { return a + b; }
    bool onBoolCallback(bool value) const override { return !value; }
    void onStringCallback(const char*) const override {}
    void onStdStringCallback(std::string&) const override {}
    uint32_t onUnsignedIntCallback(uint32_t bits) override { return bits + 1; }
    uint16_t onUnsignedShortCallback(uint16_t bits) const override { return bits; }
    void onEnumParamCallback(TestEnumLib) const override {}
    TestEnumLib onEnumReturnCallback(TestEnumLib mode) const override { return mode; }
    void onAnyCallback_1(void*) const override {}
    void onAnyCallback_2(void*, int32_t) const override {}
};

struct CallbackExceptionManual {
    virtual ~CallbackExceptionManual() = default;
    virtual int32_t callJava(int32_t input) = 0;
};

struct CallbackProvider {
    virtual ~CallbackProvider() = default;
    virtual TestBase* provide(TestBase& requested) = 0;
};

class CallbackDriver {
    Events::CallbackClass* retained = nullptr;
    inline static int32_t active = 0;

    static int32_t firstThree(CallbackClassManual* target, TestBase& value) {
        if (!target) throw std::invalid_argument("Missing callback");
        target->onVoidCallback(value, nullptr);
        if (!target->onBoolCallback(false)) return -1;
        return target->onIntCallback(value.value(), value.score());
    }

public:
    static int32_t dispatch(Events::CallbackClass* target, TestBase& value) {
        return firstThree(target, value);
    }
    static int32_t dispatchManual(CallbackClassManual* target, TestBase& value) {
        int32_t result = firstThree(target, value);
        if (target->onFloatCallback(6.5f, 2.0f) != 4.5f) return -2;
        target->onStringCallback("Caf\xc3\xa9");
        return result;
    }
    static int32_t dispatchAll(Events::CallbackClass* target, TestBase& value) {
        int32_t result = dispatchManual(target, value);
        std::string text("x\0\xce\xb2", 4);
        target->onStdStringCallback(text);
        if (target->onUnsignedIntCallback(0xfedcba98u) != 0xfedcba9bu) return -3;
        if (target->onUnsignedShortCallback(0x8123u) != 0x8128u) return -4;
        target->onEnumParamCallback(TEST_SECOND);
        if (target->onEnumReturnCallback(TEST_FIRST) != TEST_DEFAULT) return -5;
        target->onAnyCallback_1(&value);
        target->onAnyCallback_2(&value, 17);
        return result;
    }
    static int32_t dispatchException(CallbackExceptionManual* target, int32_t input) {
        if (!target) throw std::invalid_argument("Missing exception callback");
        return target->callJava(input);
    }
    static int32_t dispatchPartial(DefaultCallbackClass* target) {
        if (!target || !target->onBoolCallback(false)) return -1;
        return target->onIntCallback(10, 20) + static_cast<int32_t>(target->onFloatCallback(6, 2))
                + static_cast<int32_t>(target->onUnsignedIntCallback(9));
    }
    static int32_t dispatchDefault() {
        DefaultCallbackClass target;
        return dispatchPartial(&target);
    }
    static int32_t dispatchProvider(CallbackProvider* target, TestBase& expected) {
        // The caller keeps the returned object alive for this synchronous call.
        if (!target) throw std::invalid_argument("Missing provider");
        TestBase* provided = target->provide(expected);
        return provided == &expected ? provided->score() : -1;
    }
    void setPrimary(Events::CallbackClass* target) {
        active += (target != nullptr) - (retained != nullptr);
        retained = target;
    }
    int32_t dispatchRetained(TestBase& value) { return dispatch(retained, value); }
    static int32_t activeRegistrations() { return active; }
};
