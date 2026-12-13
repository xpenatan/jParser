package demo.game.scenarios;

import demo.testlib.TestLib;

public final class ArrayCalls {
    public static void verify(TestLib api) {
        boolean[] flags = {true, false};
        boolean[] resultBoolean = api.reverseBoolean(flags);
        check(!flags[0] && flags[1] && !resultBoolean[0] && resultBoolean[1], "boolean[]");

        byte[] octets = {(byte) 0x81, (byte) 7};
        byte[] resultOctets = api.reverseOctets(octets);
        check(octets[0] == (byte) 7 && octets[1] == (byte) 0x81 && resultOctets[0] == (byte) 7 && resultOctets[1] == (byte) 0x81, "byte[]");

        short[] shorts = {Short.MIN_VALUE, (short) 7};
        short[] resultShorts = api.reverseShorts(shorts);
        check(shorts[0] == (short) 7 && shorts[1] == Short.MIN_VALUE && resultShorts[0] == (short) 7 && resultShorts[1] == Short.MIN_VALUE, "short[]");

        int[] ints = {Integer.MIN_VALUE, 13};
        int[] resultInts = api.reverseInts(ints);
        check(ints[0] == 13 && ints[1] == Integer.MIN_VALUE && resultInts[0] == 13 && resultInts[1] == Integer.MIN_VALUE, "int[]");

        long[] longs = {0xf123456789abcdefL, -7L};
        long[] resultLongs = api.reverseLongs(longs);
        check(longs[0] == -7L && longs[1] == 0xf123456789abcdefL && resultLongs[0] == -7L && resultLongs[1] == 0xf123456789abcdefL, "long[]");

        float[] floats = {-0.125f, 1.5f};
        float[] resultFloats = api.reverseFloats(floats);
        check(floats[0] == 1.5f && floats[1] == -0.125f && resultFloats[0] == 1.5f && resultFloats[1] == -0.125f, "float[]");

        double[] doubles = {-0.125, 1.5};
        double[] resultDoubles = api.reverseDoubles(doubles);
        check(doubles[0] == 1.5 && doubles[1] == -0.125 && resultDoubles[0] == 1.5 && resultDoubles[1] == -0.125, "double[]");

        check(api.reverseInts(new int[0]).length == 0, "empty array");
        resultInts[0] = 99;
        check(ints[0] == 13, "independent result storage");
    }

    private static void check(boolean condition, String type) {
        if (!condition) throw new IllegalStateException("Array transfer failed for " + type);
    }

    private ArrayCalls() {}
}
