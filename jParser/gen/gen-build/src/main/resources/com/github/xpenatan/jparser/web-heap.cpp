// emmalloc can use disjoint regions retained by the owner of the linear memory.
#include <emscripten.h>
#include <stdint.h>
#include <stddef.h>

extern "C" {
void emscripten_notify_memory_growth(size_t);

static uintptr_t regionStart;
static uintptr_t cursor;
static uintptr_t limit;

EM_JS(uintptr_t, jp_claim_region, (size_t size), {
    return Module['jpAllocateRegion'](size);
});

EMSCRIPTEN_KEEPALIVE void jp_refresh_heap() {
    emscripten_notify_memory_growth(0);
}

void* __wrap__sbrk64(int64_t bytes) {
    if (bytes == 0) return (void*)cursor;
    if (bytes < 0) {
        // emmalloc_trim returns the free tail of its most recent region.
        if (bytes < -(int64_t)(cursor - regionStart)) return (void*)-1;
        uintptr_t previous = cursor;
        cursor -= (uintptr_t)(-bytes) & ~7u;
        return (void*)previous;
    }
    if (bytes > INT32_MAX - 7) return (void*)-1;
    size_t size = (bytes + 7) & ~7;
    if (size > limit - cursor) {
        size_t region = size < 65536 ? 65536 : size;
        uintptr_t start = jp_claim_region(region);
        if (!start) return (void*)-1;
        regionStart = cursor = start;
        limit = start + region;
    }
    uintptr_t result = cursor;
    cursor += size;
    return (void*)result;
}

void* __wrap_sbrk(intptr_t bytes) {
    return __wrap__sbrk64(bytes);
}
}
