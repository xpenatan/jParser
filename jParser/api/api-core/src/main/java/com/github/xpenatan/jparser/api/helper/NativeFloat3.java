package com.github.xpenatan.jparser.api.helper;

import com.github.xpenatan.jparser.api.NativeMemory;

public final class NativeFloat3 extends NativeMemory.Storage {
    public NativeFloat3(NativeMemory memory, float x, float y, float z) {
        super(memory, 4, 3);
        set(x, y, z);
    }

    public float x() { return Float.intBitsToFloat((int)load(0)); }
    public float y() { return Float.intBitsToFloat((int)load(1)); }
    public float z() { return Float.intBitsToFloat((int)load(2)); }

    public void set(float x, float y, float z) {
        store(0, Float.floatToRawIntBits(x));
        store(1, Float.floatToRawIntBits(y));
        store(2, Float.floatToRawIntBits(z));
    }
}
