package demo.game.scenarios;

import demo.testlib.TestLib;

public final class ScalarCalls {
    private ScalarCalls() {
    }

    public static void verify(TestLib api) {
        check(api.invert(false) && !api.invert(true), "boolean input and return");
        check(api.signedByte((byte) -128) == -128 && api.signedByte((byte) 127) == 127, "signed byte");
        check(api.octetBits((byte) 0x81) == (byte) 0x81, "octet bits");
        check(api.signedShort((short) -32768) == -32768 && api.signedShort((short) 32767) == 32767, "signed short");
        check(api.shortBits((short) 0xfedc) == (short) 0xfedc, "unsigned short bits");
        check(api.octetBits((byte) -1) == -1 && api.octetBits((byte) 0) == 0, "unsigned byte boundaries");
        check(api.shortBits((short) -1) == -1 && api.shortBits((short) 0) == 0, "unsigned short boundaries");
        check(api.signedInt(Integer.MIN_VALUE) == Integer.MIN_VALUE && api.signedInt(Integer.MAX_VALUE) == Integer.MAX_VALUE, "signed int boundaries");
        check(api.intBits(-1) == -1 && api.intBits(0) == 0, "unsigned int boundaries");
        check(api.longBits(-1L) == -1L && api.longBits(0L) == 0L, "unsigned long long boundaries");
        check(api.intBits(0xfedcba98) == 0xfedcba98, "unsigned 32-bit bits");
        check(api.signedLong(Long.MIN_VALUE) == Long.MIN_VALUE && api.signedLong(Long.MAX_VALUE) == Long.MAX_VALUE,
                "signed 64-bit limits");
        check(api.longBits(0x8123456789abcdefL) == 0x8123456789abcdefL, "unsigned 64-bit bits");
        check(api.single(-0.125f) == 0.125f && api.single(Float.POSITIVE_INFINITY) == Float.NEGATIVE_INFINITY,
                "float");
        check(api.twice(1.0000000000000002) == 2.0000000000000004, "double precision");
        check(api.select(8) == 7 && api.select(8.0) == 8.25, "integer and double overloads");
        check(api.combine((byte) -2, (short) 7, 11, 4L, 0.5f, 0.125, true) == -16.625, "mixed arguments");
    }

    private static void check(boolean passed, String signature) {
        if (!passed) throw new RuntimeException("Scalar call failed: " + signature);
    }
}
