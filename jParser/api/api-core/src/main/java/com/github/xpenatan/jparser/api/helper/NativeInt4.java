package com.github.xpenatan.jparser.api.helper;

import com.github.xpenatan.jparser.api.NativeMemory;

public final class NativeInt4 extends NativeMemory.Storage {
    public NativeInt4(NativeMemory memory, int x, int y, int z, int w) {
        super(memory, 4, 4);
        set(x, y, z, w);
    }

    public int x() { return (int)load(0); }
    public int y() { return (int)load(1); }
    public int z() { return (int)load(2); }
    public int w() { return (int)load(3); }

    public void set(int x, int y, int z, int w) {
        store(0, x);
        store(1, y);
        store(2, z);
        store(3, w);
    }
}
