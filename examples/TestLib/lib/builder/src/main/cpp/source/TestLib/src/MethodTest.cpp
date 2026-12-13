#include "testlib/TestLib.hpp"
#include <limits>
#ifndef __EMSCRIPTEN__
#include <thread>
#endif

int32_t MethodTest::notifyFromWorker(int32_t number) {
#ifdef __EMSCRIPTEN__
    // The single-threaded browser build delivers callbacks on the calling thread.
    return notifyValue(number);
#else
    int32_t status = -1;
    std::thread worker([&] { status = notifyValue(number); });
    worker.join();
    return status;
#endif
}

std::int32_t MethodTest::add(std::int32_t delta) noexcept {
    const auto next = static_cast<std::int64_t>(current_) + delta;
    if (next < std::numeric_limits<std::int32_t>::min() ||
        next > std::numeric_limits<std::int32_t>::max()) {
        return 1;
    }
    current_ = static_cast<std::int32_t>(next);
    return 0;
}
