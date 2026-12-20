package com.github.xpenatan.jparser.api.helper;

import com.github.xpenatan.jparser.api.NativeMemory;

public final class NativeLongArray extends NativeArray {
    public NativeLongArray(NativeMemory memory, int size) { super(memory, 8, size); }
    public long get(int index) { return load(index); }
    public void set(int index, long value) { store(index, value); }

    public void copyFrom(long[] src, int srcPos, int destPos, int length) {
        range(srcPos, src.length, destPos, size(), length);
        for (int i = 0; i < length; i++) set(destPos + i, src[srcPos + i]);
    }

    public void copyTo(long[] dest, int srcPos, int destPos, int length) {
        range(srcPos, size(), destPos, dest.length, length);
        for (int i = 0; i < length; i++) dest[destPos + i] = get(srcPos + i);
    }
}
