package com.github.xpenatan.jparser.api.helper;

import com.github.xpenatan.jparser.api.NativeMemory;

public final class NativeDouble extends NativeMemory.Storage {
    public NativeDouble(NativeMemory memory, double value) {
        super(memory, 8, 1);
        set(value);
    }

    public double get() { return Double.longBitsToDouble(load(0)); }

    public void set(double value) {
        store(0, Double.doubleToRawLongBits(value));
    }
}
