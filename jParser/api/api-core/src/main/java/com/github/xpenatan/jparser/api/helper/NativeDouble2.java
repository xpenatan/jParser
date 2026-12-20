package com.github.xpenatan.jparser.api.helper;

import com.github.xpenatan.jparser.api.NativeMemory;

public final class NativeDouble2 extends NativeMemory.Storage {
    public NativeDouble2(NativeMemory memory, double x, double y) {
        super(memory, 8, 2);
        set(x, y);
    }

    public double x() { return Double.longBitsToDouble(load(0)); }
    public double y() { return Double.longBitsToDouble(load(1)); }

    public void set(double x, double y) {
        store(0, Double.doubleToRawLongBits(x));
        store(1, Double.doubleToRawLongBits(y));
    }
}
