package com.github.xpenatan.jparser.api.helper;

import com.github.xpenatan.jparser.api.NativeMemory;

public final class NativeFloat2 extends NativeMemory.Storage {
    public NativeFloat2(NativeMemory memory, float x, float y) {
        super(memory, 4, 2);
        set(x, y);
    }

    public float x() { return Float.intBitsToFloat((int)load(0)); }
    public float y() { return Float.intBitsToFloat((int)load(1)); }

    public void set(float x, float y) {
        store(0, Float.floatToRawIntBits(x));
        store(1, Float.floatToRawIntBits(y));
    }
}
