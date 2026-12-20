#pragma once
#include <corelib/abi.h>
#include <corelib/State.hpp>
class Writer {
public:
    static void* stamp(void* data, int32_t size) {
        if (size != 4 || !data) return nullptr;
        auto* bytes = static_cast<uint8_t*>(data);
        if (bytes[0] != 5 || bytes[3] != 8) return nullptr;
        bytes[0] = 89;
        return data;
    }

    int64_t write(State* supplied, int32_t number) {
        auto state = jp_corelib_v1_current();
        if (static_cast<uintptr_t>(state) != reinterpret_cast<uintptr_t>(supplied)) return 0;
        jp_corelib_v1_set(state,number);
        return state;
    }
};
