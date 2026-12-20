package com.github.xpenatan.jparser.api.helper;

import com.github.xpenatan.jparser.api.NativeMemory;

public final class NativeFloat4 extends NativeMemory.Storage {
    public NativeFloat4(NativeMemory memory, float x, float y, float z, float w) {
        super(memory, 4, 4);
        set(x, y, z, w);
    }

    public float x() { return Float.intBitsToFloat((int)load(0)); }
    public float y() { return Float.intBitsToFloat((int)load(1)); }
    public float z() { return Float.intBitsToFloat((int)load(2)); }
    public float w() { return Float.intBitsToFloat((int)load(3)); }

    public void set(float x, float y, float z, float w) {
        store(0, Float.floatToRawIntBits(x));
        store(1, Float.floatToRawIntBits(y));
        store(2, Float.floatToRawIntBits(z));
        store(3, Float.floatToRawIntBits(w));
    }
}
