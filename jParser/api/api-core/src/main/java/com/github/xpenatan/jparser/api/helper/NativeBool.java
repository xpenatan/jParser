package com.github.xpenatan.jparser.api.helper;

import com.github.xpenatan.jparser.api.NativeMemory;

public final class NativeBool extends NativeMemory.Storage {
    public NativeBool(NativeMemory memory, boolean value) {
        super(memory, 1, 1);
        set(value);
    }

    public boolean get() { return load(0) != 0; }

    public void set(boolean value) {
        store(0, value ? 1 : 0);
    }
}
