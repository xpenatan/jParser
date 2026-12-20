package com.github.xpenatan.jparser.api.helper;

import com.github.xpenatan.jparser.api.NativeMemory;

public final class NativeByteArray extends NativeArray {
    public NativeByteArray(NativeMemory memory, int size) { super(memory, 1, size); }
    public byte get(int index) { return (byte)load(index); }
    public void set(int index, byte value) { store(index, value); }

    public void copyFrom(byte[] src, int srcPos, int destPos, int length) {
        range(srcPos, src.length, destPos, size(), length);
        for (int i = 0; i < length; i++) set(destPos + i, src[srcPos + i]);
    }

    public void copyTo(byte[] dest, int srcPos, int destPos, int length) {
        range(srcPos, size(), destPos, dest.length, length);
        for (int i = 0; i < length; i++) dest[destPos + i] = get(srcPos + i);
    }
}
