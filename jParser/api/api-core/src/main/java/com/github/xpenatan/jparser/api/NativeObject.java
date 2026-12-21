package com.github.xpenatan.jparser.api;

/** A native address and its ownership. Keep referenced native storage alive for every use. */
public abstract class NativeObject {
    private static final byte OWNED = 0, REFERENCE = 1, RELEASED = 2;

    private long native_address;
    private byte ownership;
    private NativeBuffer.Scope buffers;

    protected NativeObject() {
        throw new JParserException("Compile-only jParser API");
    }

    protected NativeObject(long address, boolean ownsMemory) {
        if (address == 0) throw new JParserException("Native creation failed");
        native_address = address;
        ownership = ownsMemory ? OWNED : REFERENCE;
    }

    /** Only reports whether this wrapper has been cleared. */
    public final boolean isDisposed() {
        return native_address == 0;
    }

    public final boolean native_hasOwnership() {
        return ownership == OWNED && native_address != 0;
    }

    public long native_getAddressLong() {
        if (isDisposed()) throw new JParserException("Closed native handle");
        return native_address;
    }

    protected abstract String native_target();

    public final long native_getAddressLong(String target) {
        if (!native_target().equals(target)) throw new JParserException("Incompatible native binding target");
        return native_getAddressLong();
    }

    protected final synchronized NativeBuffer.Scope native_bufferScope() {
        native_getAddressLong();
        if (buffers == null) buffers = new NativeBuffer.Scope(this);
        return buffers;
    }

    private synchronized void invalidate(boolean callbackEnded) {
        if (buffers != null) {
            synchronized (buffers) {
                if (callbackEnded) buffers.expireCallback();
                else buffers.invalidate();
                native_address = 0;
            }
            buffers = null;
        } else native_address = 0;
    }

    /** Generated callback dispatch always ends the argument's lifetime in finally. */
    public static void native_endCallback(NativeObject argument) {
        if (argument != null && argument.ownership == REFERENCE) argument.invalidate(true);
    }

    protected void checkListeners() {}
    protected void detachListeners() {}
    protected void deleteNative(long address) {}

    protected void dispose() {
        if (isDisposed()) return;
        if (ownership != REFERENCE) {
            checkListeners();
            detachListeners();
        }
        long address = native_hasOwnership() ? native_getAddressLong() : 0;
        invalidate(false);
        if (address != 0) deleteNative(address);
    }

    public final void native_releaseOwnership() {
        if (!native_hasOwnership()) throw new JParserException("Not an owner");
        if (buffers != null) buffers.invalidate();
        ownership = RELEASED;
    }

    public final void native_takeOwnership() {
        if (isDisposed() || ownership != RELEASED) throw new JParserException("Cannot claim handle");
        ownership = OWNED;
    }

    public final void native_reset() {
        if (native_hasOwnership()) throw new JParserException("Live owner");
        dispose();
    }

    /** Reuse a cleared wrapper as a non-owning reference to the same native type. */
    public final void native_copy(NativeObject other) {
        if (!isDisposed() || other == null || getClass() != other.getClass())
            throw new JParserException("Invalid native copy");
        other.native_getAddressLong(native_target());
        copyNativeAddress(other);
        ownership = REFERENCE;
    }

    // C++ subclasses also copy their adjusted addresses.
    protected void copyNativeAddress(NativeObject other) {
        native_address = other.native_address;
    }
}
