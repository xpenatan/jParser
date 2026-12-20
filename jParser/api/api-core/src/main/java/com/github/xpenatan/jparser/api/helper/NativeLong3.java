package com.github.xpenatan.jparser.api.helper;

import com.github.xpenatan.jparser.api.NativeMemory;

public final class NativeLong3 extends NativeMemory.Storage {
    public NativeLong3(NativeMemory memory, long x, long y, long z) {
        super(memory, 8, 3);
        set(x, y, z);
    }

    public long x() { return load(0); }
    public long y() { return load(1); }
    public long z() { return load(2); }

    public void set(long x, long y, long z) {
        store(0, x);
        store(1, y);
        store(2, z);
    }
}
