package com.github.xpenatan.jparser.api;

/**
 * A borrowed byte range. The producer owns the memory. A slice shares storage and expires
 * with its parent. Generated bindings acquire a lease only for a synchronous native call.
 */
public final class NativeBuffer {
    private final Scope scope;
    private final long generation;
    private final int memory;
    private final long address;
    private final long length;
    private final boolean writable;

    NativeBuffer(Scope scope, long generation, int memory, long address, long length, boolean writable) {
        if (length < 0 || (address == 0 && length != 0)) throw new JParserException("Invalid native range");
        this.scope = scope;
        this.generation = generation;
        this.memory = memory;
        this.address = address;
        this.length = length;
        this.writable = writable;
    }

    public long byteSize() {
        scope.check(generation);
        return length;
    }

    public NativeBuffer slice(long offset, long bytes) {
        scope.check(generation);
        if (offset < 0 || bytes < 0 || offset > length - bytes) throw new JParserException("Native slice");
        return new NativeBuffer(scope, generation, memory, address + offset, bytes, writable);
    }

    public NativeBuffer asReadOnly() {
        scope.check(generation);
        return new NativeBuffer(scope, generation, memory, address, length, false);
    }

    /** Runtime bridge for generated consumers. The address is valid only until the lease closes. */
    public Lease borrow(NativeMemory target, boolean write) {
        if (memory != target.domain()) throw new JParserException("Different native memories");
        if (write && !writable) throw new JParserException("Read-only native buffer");
        return scope.acquire(this);
    }

    public static final class Lease implements AutoCloseable {
        private NativeBuffer buffer;

        private Lease(NativeBuffer buffer) { this.buffer = buffer; }

        public long address() {
            if (buffer == null) throw new JParserException("Expired native lease");
            buffer.scope.check(buffer.generation);
            return buffer.address;
        }

        public int intSize() {
            if (buffer == null) throw new JParserException("Expired native lease");
            buffer.scope.check(buffer.generation);
            if (buffer.length > Integer.MAX_VALUE) throw new JParserException("Native length exceeds 32 bits");
            return (int)buffer.length;
        }

        @Override public synchronized void close() {
            if (buffer != null) {
                buffer.scope.release();
                buffer = null;
            }
        }
    }

    /** The producer invalidates all outstanding views before storage changes. */
    public static final class Scope {
        public static Scope of(NativeObject owner) { return owner.native_bufferScope(); }

        private final NativeObject owner;
        private long generation;
        private int active;

        public Scope(NativeObject owner) { this.owner = owner; }

        private synchronized void check(long token) {
            if (generation != token || (owner != null && owner.isDisposed())) throw new JParserException("Expired native buffer");
        }

        synchronized NativeBuffer view(int domain, long address, long length, boolean writable) {
            check(generation);
            return new NativeBuffer(this, generation, domain, address, length, writable);
        }

        private synchronized Lease acquire(NativeBuffer buffer) {
            check(buffer.generation);
            Lease lease = new Lease(buffer);
            active++;
            return lease;
        }

        private synchronized void release() { active--; }

        // The native callback's lifetime ends even if a lease escaped the dispatch.
        synchronized void expireCallback() { generation++; }

        public synchronized void invalidate() {
            if (active != 0) throw new JParserException("Native buffer is in use");
            generation++;
        }
    }
}
