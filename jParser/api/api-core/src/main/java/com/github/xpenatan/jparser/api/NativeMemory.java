package com.github.xpenatan.jparser.api;

import com.github.xpenatan.jparser.api.helper.*;

/** Allocator of a loaded binding. Native libraries share process memory. Each web heap has its own domain. */
public abstract class NativeMemory {
    protected NativeMemory() {}

    /** Zero identifies process memory. The web loader assigns positive ids to Emscripten heaps. */
    protected int domain() { return 0; }

    public final boolean sharesMemoryWith(NativeMemory other) { return domain() == other.domain(); }

    /**
     * Native memory ABI v1. Zero resizes, 2 clears a range, positive widths (1/4/8) load
     * and negative widths store. Commands from 16 on query library-specific views.
     */
    protected abstract long access(int operation, long address, long value);

    protected final NativeBuffer view(NativeBuffer.Scope scope, long address, long bytes, boolean writable) {
        return scope.view(domain(), address, bytes, writable);
    }

    /** Query pointer and extent together. Only the size descriptor is temporary, never the payload. */
    protected final NativeBuffer query(NativeBuffer.Scope scope, int command, long owner, boolean writable) {
        long descriptor = access(0, 0, 8);
        if (descriptor == 0) throw new OutOfMemoryError("Native descriptor");
        try {
            long address = access(command, owner, descriptor);
            long length = access(8, descriptor, 0);
            if (length < 0) throw new IllegalStateException("Invalid native buffer extent");
            return view(scope, address, length, writable);
        } finally {
            access(0, descriptor, 0);
        }
    }

    /** Common storage for owned helpers. Resizing and destruction always use the original allocator. */
    public abstract static class Storage implements AutoCloseable, NativeLifetime {
        private final NativeMemory memory;
        private final NativeBuffer.Scope scope = new NativeBuffer.Scope(this);
        private final int width;
        private long address;
        private int count;
        private boolean closed;

        protected Storage(NativeMemory memory, int width, int length) {
            if (width != 1 && width != 4 && width != 8) throw new IllegalArgumentException("Unsupported element size");
            this.memory = memory;
            this.width = width;
            resizeStorage(length);
        }

        protected final synchronized void resizeStorage(int size) {
            checkOpen();
            if (size < 0 || size > Integer.MAX_VALUE / width) throw new IllegalArgumentException("Invalid native size");
            if (size == count) return;
            scope.invalidate();
            long next = memory.access(0, address, (long)size * width);
            if (next == 0 && size != 0) throw new OutOfMemoryError("Native allocation failed");
            if (size > count) memory.access(2, next + (long)count * width, (long)(size - count) * width);
            address = next;
            count = size;
        }

        private void checkOpen() {
            if (closed) throw new IllegalStateException("Native storage is closed");
        }

        protected final synchronized int length() { checkOpen(); return count; }

        private long at(int index) {
            checkOpen();
            if (index < 0 || index >= count) throw new IndexOutOfBoundsException("Native element");
            return address + (long)index * width;
        }

        protected final synchronized long load(int index) { return memory.access(width, at(index), 0); }
        protected final synchronized void store(int index, long value) { memory.access(-width, at(index), value); }

        public final synchronized NativeBuffer bytes() {
            checkOpen();
            return memory.view(scope, address, (long)width * count, true);
        }

        @Override public final boolean jParserAlive() { return !closed; }

        @Override public final synchronized void close() {
            if (closed) return;
            scope.invalidate();
            closed = true;
            if (address != 0) memory.access(0, address, 0);
            address = 0;
        }

        public final void dispose() { close(); }
    }

    public final NativeIntArray ints(int size) { return new NativeIntArray(this, size); }
    public final NativeInt intValue(int value) { return new NativeInt(this, value); }
    public final NativeInt2 int2(int x, int y) { return new NativeInt2(this, x, y); }
    public final NativeInt3 int3(int x, int y, int z) { return new NativeInt3(this, x, y, z); }
    public final NativeInt4 int4(int x, int y, int z, int w) { return new NativeInt4(this, x, y, z, w); }
    public final NativeFloatArray floats(int size) { return new NativeFloatArray(this, size); }
    public final NativeFloat floatValue(float value) { return new NativeFloat(this, value); }
    public final NativeFloat2 float2(float x, float y) { return new NativeFloat2(this, x, y); }
    public final NativeFloat3 float3(float x, float y, float z) { return new NativeFloat3(this, x, y, z); }
    public final NativeFloat4 float4(float x, float y, float z, float w) { return new NativeFloat4(this, x, y, z, w); }
    public final NativeDoubleArray doubles(int size) { return new NativeDoubleArray(this, size); }
    public final NativeDouble doubleValue(double value) { return new NativeDouble(this, value); }
    public final NativeDouble2 double2(double x, double y) { return new NativeDouble2(this, x, y); }
    public final NativeDouble3 double3(double x, double y, double z) { return new NativeDouble3(this, x, y, z); }
    public final NativeDouble4 double4(double x, double y, double z, double w) { return new NativeDouble4(this, x, y, z, w); }
    public final NativeLongArray longs(int size) { return new NativeLongArray(this, size); }
    public final NativeLong longValue(long value) { return new NativeLong(this, value); }
    public final NativeLong2 long2(long x, long y) { return new NativeLong2(this, x, y); }
    public final NativeLong3 long3(long x, long y, long z) { return new NativeLong3(this, x, y, z); }
    public final NativeLong4 long4(long x, long y, long z, long w) { return new NativeLong4(this, x, y, z, w); }
    public final NativeByteArray bytes(int size) { return new NativeByteArray(this, size); }
    public final NativeByte byteValue(byte value) { return new NativeByte(this, value); }
    public final NativeBoolArray bools(int size) { return new NativeBoolArray(this, size); }
    public final NativeBool boolValue(boolean value) { return new NativeBool(this, value); }
    public final NativeString string(String value) { return new NativeString(this, value); }
}
