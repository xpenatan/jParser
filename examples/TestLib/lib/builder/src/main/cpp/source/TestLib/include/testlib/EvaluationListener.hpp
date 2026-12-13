#pragma once
#include <cstdint>
#include <functional>
#include <utility>

namespace testlib {
class EvaluationListener {
public:
    virtual ~EvaluationListener() = default;
    virtual bool accept(bool positive) const = 0;
    virtual int32_t evaluate(int32_t left, int32_t right) const = 0;
};

inline int32_t runEvaluation(int32_t input, const EvaluationListener& listener) {
    return listener.accept(input >= 0) ? listener.evaluate(input, -3) : 0;
}

// Adapts jParser's scoped functions to a library that dispatches through virtual methods.
class JavaEvaluationListener final : public EvaluationListener {
public:
    JavaEvaluationListener(std::function<int32_t(int32_t, int32_t)> evaluate, std::function<bool(bool)> accept)
        : evaluate_(std::move(evaluate)), accept_(std::move(accept)) {}

    bool accept(bool positive) const override { return accept_ && accept_(positive); }
    int32_t evaluate(int32_t left, int32_t right) const override { return evaluate_(left, right); }

private:
    std::function<int32_t(int32_t, int32_t)> evaluate_;
    std::function<bool(bool)> accept_;
};
}
