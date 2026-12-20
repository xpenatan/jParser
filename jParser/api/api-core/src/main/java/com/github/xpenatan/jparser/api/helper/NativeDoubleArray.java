package com.github.xpenatan.jparser.api.helper;

import com.github.xpenatan.jparser.api.NativeMemory;

public final class NativeDoubleArray extends NativeArray {
    public NativeDoubleArray(NativeMemory memory, int size) { super(memory, 8, size); }
    public double get(int index) { return Double.longBitsToDouble(load(index)); }
    public void set(int index, double value) { store(index, Double.doubleToRawLongBits(value)); }

    public void copyFrom(double[] src, int srcPos, int destPos, int length) {
        range(srcPos, src.length, destPos, size(), length);
        for (int i = 0; i < length; i++) set(destPos + i, src[srcPos + i]);
    }

    public void copyTo(double[] dest, int srcPos, int destPos, int length) {
        range(srcPos, size(), destPos, dest.length, length);
        for (int i = 0; i < length; i++) dest[destPos + i] = get(srcPos + i);
    }
}
