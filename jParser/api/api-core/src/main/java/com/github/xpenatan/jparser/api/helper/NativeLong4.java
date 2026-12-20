package com.github.xpenatan.jparser.api.helper;

import com.github.xpenatan.jparser.api.NativeMemory;

public final class NativeLong4 extends NativeMemory.Storage {
    public NativeLong4(NativeMemory memory, long x, long y, long z, long w) {
        super(memory, 8, 4);
        set(x, y, z, w);
    }

    public long x() { return load(0); }
    public long y() { return load(1); }
    public long z() { return load(2); }
    public long w() { return load(3); }

    public void set(long x, long y, long z, long w) {
        store(0, x);
        store(1, y);
        store(2, z);
        store(3, w);
    }
}
