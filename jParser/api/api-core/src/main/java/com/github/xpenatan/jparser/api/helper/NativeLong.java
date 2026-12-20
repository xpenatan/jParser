package com.github.xpenatan.jparser.api.helper;

import com.github.xpenatan.jparser.api.NativeMemory;

public final class NativeLong extends NativeMemory.Storage {
    public NativeLong(NativeMemory memory, long value) {
        super(memory, 8, 1);
        set(value);
    }

    public long get() { return load(0); }

    public void set(long value) {
        store(0, value);
    }
}
