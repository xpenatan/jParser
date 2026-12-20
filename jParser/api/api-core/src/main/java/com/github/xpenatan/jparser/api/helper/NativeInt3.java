package com.github.xpenatan.jparser.api.helper;

import com.github.xpenatan.jparser.api.NativeMemory;

public final class NativeInt3 extends NativeMemory.Storage {
    public NativeInt3(NativeMemory memory, int x, int y, int z) {
        super(memory, 4, 3);
        set(x, y, z);
    }

    public int x() { return (int)load(0); }
    public int y() { return (int)load(1); }
    public int z() { return (int)load(2); }

    public void set(int x, int y, int z) {
        store(0, x);
        store(1, y);
        store(2, z);
    }
}
