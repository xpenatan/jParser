#pragma once

#include <cstdint>
#include <vector>

class TestBase {
protected:
    int32_t number;
    explicit TestBase(int32_t initial) : number(initial) {}

public:
    inline static int32_t destroyed = 0;
    virtual ~TestBase() { ++destroyed; }
    int32_t value() const { return number; }
    virtual int32_t score() const { return number; }
    int32_t offset(int32_t delta) const { return number + delta; }
    TestBase& asBase() { return *this; }
};

class TestDerived : public TestBase {
public:
    inline static int32_t destroyed = 0;
    explicit TestDerived(int32_t initial) : TestBase(initial) {}
    ~TestDerived() override { ++destroyed; }
    int32_t score() const override { return number * 2; }
    void add(int32_t delta) { number += delta; }
    int32_t offset(int32_t a, int32_t b) const { return number + a + b; }
};

struct TestObjectHelper {
    static void* getPointer(TestBase* instance) { return instance; }
    static int32_t readScore(const TestBase& instance) { return instance.score(); }
    static int32_t sumScores(const std::vector<TestBase*>& values) {
        int32_t sum = 0;
        for (const auto* value : values) if (value) sum += value->score();
        return sum;
    }
    static int32_t baseDestroyed() { return TestBase::destroyed; }
    static int32_t derivedDestroyed() { return TestDerived::destroyed; }
};
