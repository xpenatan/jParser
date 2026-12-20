package com.github.xpenatan.jparser.api.helper;

import com.github.xpenatan.jparser.api.NativeMemory;

public final class NativeFloat extends NativeMemory.Storage {
    public NativeFloat(NativeMemory memory, float value) {
        super(memory, 4, 1);
        set(value);
    }

    public float get() { return Float.intBitsToFloat((int)load(0)); }

    public void set(float value) {
        store(0, Float.floatToRawIntBits(value));
    }
}
