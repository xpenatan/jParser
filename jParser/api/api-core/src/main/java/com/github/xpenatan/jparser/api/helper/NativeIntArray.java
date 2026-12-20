package com.github.xpenatan.jparser.api.helper;

import com.github.xpenatan.jparser.api.NativeMemory;

public final class NativeIntArray extends NativeArray {
    public NativeIntArray(NativeMemory memory, int size) { super(memory, 4, size); }
    public int get(int index) { return (int)load(index); }
    public void set(int index, int value) { store(index, value); }

    public void copyFrom(int[] src, int srcPos, int destPos, int length) {
        range(srcPos, src.length, destPos, size(), length);
        for (int i = 0; i < length; i++) set(destPos + i, src[srcPos + i]);
    }

    public void copyTo(int[] dest, int srcPos, int destPos, int length) {
        range(srcPos, size(), destPos, dest.length, length);
        for (int i = 0; i < length; i++) dest[destPos + i] = get(srcPos + i);
    }
}
