#pragma once
#include <cstdlib>
#include <cstring>
#include <cstdint>

// One inline implementation across a static link. Dynamic libraries use their own CRT.
namespace jparser_memory_v1 {
    inline int64_t access(int32_t command, int64_t address, int64_t value) {
        auto data = reinterpret_cast<void*>(static_cast<uintptr_t>(address));
        if (command == 0) {
            if (value == 0) { std::free(data); return 0; }
            if (value < 0 || uint64_t(value) > SIZE_MAX) return 0;
            return reinterpret_cast<uintptr_t>(std::realloc(data, static_cast<size_t>(value)));
        }
        switch (command) {
            case 2: std::memset(data, 0, static_cast<size_t>(value)); break;
            case 1: return *static_cast<uint8_t*>(data);
            case -1: *static_cast<uint8_t*>(data) = static_cast<uint8_t>(value); break;
            case 4: { int32_t i; std::memcpy(&i, data, 4); return i; }
            case -4: { uint32_t i = static_cast<uint32_t>(value); std::memcpy(data, &i, 4); break; }
            case 8: std::memcpy(&value, data, 8); return value;
            case -8: std::memcpy(data, &value, 8); break;
        }
        return 0;
    }
}
