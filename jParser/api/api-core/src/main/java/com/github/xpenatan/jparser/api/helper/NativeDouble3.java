package com.github.xpenatan.jparser.api.helper;

import com.github.xpenatan.jparser.api.NativeMemory;

public final class NativeDouble3 extends NativeMemory.Storage {
    public NativeDouble3(NativeMemory memory, double x, double y, double z) {
        super(memory, 8, 3);
        set(x, y, z);
    }

    public double x() { return Double.longBitsToDouble(load(0)); }
    public double y() { return Double.longBitsToDouble(load(1)); }
    public double z() { return Double.longBitsToDouble(load(2)); }

    public void set(double x, double y, double z) {
        store(0, Double.doubleToRawLongBits(x));
        store(1, Double.doubleToRawLongBits(y));
        store(2, Double.doubleToRawLongBits(z));
    }
}
