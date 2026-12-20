package com.github.xpenatan.jparser.api.helper;

import com.github.xpenatan.jparser.api.NativeMemory;

public final class NativeInt2 extends NativeMemory.Storage {
    public NativeInt2(NativeMemory memory, int x, int y) {
        super(memory, 4, 2);
        set(x, y);
    }

    public int x() { return (int)load(0); }
    public int y() { return (int)load(1); }

    public void set(int x, int y) {
        store(0, x);
        store(1, y);
    }
}
