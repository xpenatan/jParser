package com.github.xpenatan.jparser.api.helper;

import com.github.xpenatan.jparser.api.NativeMemory;

public final class NativeByte extends NativeMemory.Storage {
    public NativeByte(NativeMemory memory, byte value) {
        super(memory, 1, 1);
        set(value);
    }

    public byte get() { return (byte)load(0); }

    public void set(byte value) {
        store(0, value);
    }
}
