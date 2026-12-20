package com.github.xpenatan.jparser.api.helper;

import com.github.xpenatan.jparser.api.NativeMemory;

public final class NativeDouble4 extends NativeMemory.Storage {
    public NativeDouble4(NativeMemory memory, double x, double y, double z, double w) {
        super(memory, 8, 4);
        set(x, y, z, w);
    }

    public double x() { return Double.longBitsToDouble(load(0)); }
    public double y() { return Double.longBitsToDouble(load(1)); }
    public double z() { return Double.longBitsToDouble(load(2)); }
    public double w() { return Double.longBitsToDouble(load(3)); }

    public void set(double x, double y, double z, double w) {
        store(0, Double.doubleToRawLongBits(x));
        store(1, Double.doubleToRawLongBits(y));
        store(2, Double.doubleToRawLongBits(z));
        store(3, Double.doubleToRawLongBits(w));
    }
}
