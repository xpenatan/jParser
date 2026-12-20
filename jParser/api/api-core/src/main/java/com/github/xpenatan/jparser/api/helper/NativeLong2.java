package com.github.xpenatan.jparser.api.helper;

import com.github.xpenatan.jparser.api.NativeMemory;

public final class NativeLong2 extends NativeMemory.Storage {
    public NativeLong2(NativeMemory memory, long x, long y) {
        super(memory, 8, 2);
        set(x, y);
    }

    public long x() { return load(0); }
    public long y() { return load(1); }

    public void set(long x, long y) {
        store(0, x);
        store(1, y);
    }
}
