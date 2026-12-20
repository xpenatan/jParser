#pragma once
#include <corelib/abi.h>
#include <stdexcept>
class Reader {
public:
    static int32_t firstByte(void* data, int32_t size) {
        return size == 0 ? -1 : *static_cast<uint8_t*>(data);
    }

    static int32_t read() {
        auto state = jp_corelib_v1_current();
        if (!state) throw std::logic_error("Reader requires an active core context");
        return jp_corelib_v1_get(state);
    }
};
