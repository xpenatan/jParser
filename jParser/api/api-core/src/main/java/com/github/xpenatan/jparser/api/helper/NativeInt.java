package com.github.xpenatan.jparser.api.helper;

import com.github.xpenatan.jparser.api.NativeMemory;

public final class NativeInt extends NativeMemory.Storage {
    public NativeInt(NativeMemory memory, int value) {
        super(memory, 4, 1);
        set(value);
    }

    public int get() { return (int)load(0); }

    public void set(int value) {
        store(0, value);
    }
}
