package com.github.xpenatan.jparser.api.helper;

import com.github.xpenatan.jparser.api.NativeMemory;

public final class NativeFloatArray extends NativeArray {
    public NativeFloatArray(NativeMemory memory, int size) { super(memory, 4, size); }
    public float get(int index) { return Float.intBitsToFloat((int)load(index)); }
    public void set(int index, float value) { store(index, Float.floatToRawIntBits(value)); }

    public void copyFrom(float[] src, int srcPos, int destPos, int length) {
        range(srcPos, src.length, destPos, size(), length);
        for (int i = 0; i < length; i++) set(destPos + i, src[srcPos + i]);
    }

    public void copyTo(float[] dest, int srcPos, int destPos, int length) {
        range(srcPos, size(), destPos, dest.length, length);
        for (int i = 0; i < length; i++) dest[destPos + i] = get(srcPos + i);
    }
}
