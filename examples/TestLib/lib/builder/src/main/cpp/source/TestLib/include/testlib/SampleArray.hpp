#pragma once
#include <cstdint>
#include <stdexcept>
#include <vector>

class SampleArray {
public:
    void resize(int32_t count) {
        if (count < 0) throw std::invalid_argument("negative sample count");
        values_.resize(static_cast<std::size_t>(count));
    }
    int32_t size() const { return static_cast<int32_t>(values_.size()); }
    void put(int32_t index, int32_t value) { values_.at(index) = value; }
    int32_t at(int32_t index) const { return values_.at(index); }
private:
    std::vector<int32_t> values_;
};
