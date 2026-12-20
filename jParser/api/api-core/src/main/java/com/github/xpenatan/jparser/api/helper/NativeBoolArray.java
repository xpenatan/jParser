package com.github.xpenatan.jparser.api.helper;

import com.github.xpenatan.jparser.api.NativeMemory;

public final class NativeBoolArray extends NativeArray {
    public NativeBoolArray(NativeMemory memory, int size) { super(memory, 1, size); }
    public boolean get(int index) { return load(index) != 0; }
    public void set(int index, boolean value) { store(index, value ? 1 : 0); }

    public void copyFrom(boolean[] src, int srcPos, int destPos, int length) {
        range(srcPos, src.length, destPos, size(), length);
        for (int i = 0; i < length; i++) set(destPos + i, src[srcPos + i]);
    }

    public void copyTo(boolean[] dest, int srcPos, int destPos, int length) {
        range(srcPos, size(), destPos, dest.length, length);
        for (int i = 0; i < length; i++) dest[destPos + i] = get(srcPos + i);
    }
}
