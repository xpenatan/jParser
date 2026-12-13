#pragma once
#include "TestMode.hpp"
#include <jparser/NativeTypes.hpp>
#include <functional>
#include <stdexcept>
#include <utility>

class ValueView;

// The Binder creates a C++ subclass for each JSImplementation. jParser supplies
// a std::function directly. Both paths reach the same native registrations.
template<class Signature> struct NativeCallback;

template<class R, class... Args>
struct NativeCallback<R(Args...)> {
    virtual ~NativeCallback() = default;
    virtual R invoke(Args... args) = 0;
    R dispatch(Args... args) { return invoke(args...); }
};

using ModeCallback = NativeCallback<TestMode(TestMode)>;
using ReferenceCallback = NativeCallback<void(ValueView&, ValueView*)>;
using PointerCallback = NativeCallback<void*(void*, int)>;
using SignalCallback = NativeCallback<void()>;
using BooleanCallback = NativeCallback<bool(bool)>;
using ByteCallback = NativeCallback<char(unsigned char)>;
using ShortCallback = NativeCallback<unsigned short(short)>;
using IntCallback = NativeCallback<int(int, int)>;
using FloatCallback = NativeCallback<float(float, float)>;
using DoubleCallback = NativeCallback<double(double, unsigned int)>;
using ObjectCallback = NativeCallback<int(ValueView*)>;

template<class T>
struct TransferCallback {
    virtual ~TransferCallback() = default;
    virtual T* invoke(T* argument) = 0;
    T dispatch(T argument) {
        T* result = invoke(&argument);
        if (!result) throw std::invalid_argument("Callback must return a live transfer object");
        return *result;
    }
};

using ArrayCallback = TransferCallback<jparser::NativeInts>;
using TextCallback = TransferCallback<jparser::NativeText>;
using BytesCallback = TransferCallback<jparser::NativeBytes>;

struct WideCallback {
    virtual ~WideCallback() = default;
    virtual jparser::NativeWide* invoke(long long value, unsigned long long bits) = 0;
    uint64_t dispatch(int64_t value, uint64_t bits) {
        auto result = invoke(value, bits);
        if (!result) throw std::invalid_argument("Callback must return a live NativeWide");
        return result->bits;
    }
};

struct ValueListener {
    virtual ~ValueListener() = default;
    virtual void invoke(int value) = 0;
    int32_t dispatch(int32_t value) { invoke(value); return 0; }
};

template<class Signature> struct CallbackArgument;

template<class R, class... Args>
struct CallbackArgument<R(Args...)> {
    using Function = std::function<R(Args...)>;
    Function function;

    template<class Result, class... Parameters>
    CallbackArgument(std::function<Result(Parameters...)> callback)
        : function(callback ? Function(std::move(callback)) : Function{}) {}

    template<class Listener>
    CallbackArgument(Listener* listener)
        : function(listener ? Function([listener](Args... args) -> R { return listener->dispatch(args...); })
                            : Function{}) {}
};
