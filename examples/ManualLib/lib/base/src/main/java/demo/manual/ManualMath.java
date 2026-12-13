package demo.manual;

final class ManualMath {
    /*[-CPP;-INCLUDE]
        #include <limits>
        #include <stdexcept>
    */

    /*[-C;-NATIVE]
        return jp_manual_v1_native_sum(left, right);
    */
    static native int sum(int left, int right);

    static long sum(long left, long right) {
        return left + right;
    }

    /*[-CPP;-NATIVE]
        const int64_t doubled = static_cast<int64_t>(value) * 2;
        if (doubled < std::numeric_limits<int32_t>::min() || doubled > std::numeric_limits<int32_t>::max()) {
            throw std::overflow_error("scaled result exceeds int32");
        }
        return static_cast<int32_t>(doubled);
    */
    static native int scaled(int value);

    static long echoBits(long value) {
        return internal_native_echoBits(value);
    }

    private static native long internal_native_echoBits(long value);

    /*[-C;-NATIVE]
        return (jp_manual_v1_packed_version() >> 16) & 0xff;
    */
    /*[-JS;-NATIVE]
        return ([MODULE]._jp_manual_v1_packed_version() >>> 16) & 0xff;
    */
    static native int major();

    private static native int packedVersion();

}
