#ifndef JPARSER_NATIVE_TYPES_HPP
#define JPARSER_NATIVE_TYPES_HPP

#include <cstdint>
#include <string>
#include <vector>

namespace jparser {
using NativeText = std::string;
using NativeBytes = std::vector<std::uint8_t>;
using NativeBools = std::vector<bool>;
using NativeOctets = std::vector<std::uint8_t>;
using NativeShorts = std::vector<std::int16_t>;
using NativeInts = std::vector<std::int32_t>;
using NativeLongs = std::vector<std::int64_t>;
using NativeFloats = std::vector<float>;
using NativeDoubles = std::vector<double>;
template<class T> using NativeObjects = std::vector<T*>;

struct NativeWide {
    std::uint64_t bits;
    NativeWide(std::uint32_t high, std::uint32_t low) : bits((std::uint64_t(high) << 32) | low) {}
    std::uint32_t high() const { return static_cast<std::uint32_t>(bits >> 32); }
    std::uint32_t low() const { return static_cast<std::uint32_t>(bits); }
};

} // namespace jparser
#endif
