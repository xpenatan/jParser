package com.github.xpenatan.jparser.api;

/** Shared lifetime for generated wrappers. The address identifies the object, not its data. */
public abstract class NativeObject {
    private long self;
    private NativeObject parent;
    private long generation;
    private long parentGeneration;
    private boolean borrowed;
    private boolean released;
    private NativeBuffer.Scope buffers;

    /** Only compile-time API stubs use this constructor. */
    protected NativeObject() {
        throw new JParserException("Compile-only jParser API");
    }

    protected NativeObject(long self) {
        if (self == 0) throw new JParserException("Native creation failed");
        this.self = self;
    }

    /** A borrow with no parent is valid only for the current callback. */
    protected NativeObject(long self, NativeObject parent) {
        this(self);
        borrowed = true;
        this.parent = parent;
        if (parent != null) parentGeneration = parent.generation;
    }

    public final boolean jParserAlive() {
        return self != 0 && (parent == null || (parentGeneration == parent.generation && parent.jParserAlive()));
    }

    public final boolean jParserBorrowed() {
        return borrowed;
    }

    protected final long jParserSelf() {
        if (!jParserAlive()) throw new JParserException("Closed native handle");
        return self;
    }

    protected abstract String jParserTarget();

    protected final void jParserCheckTarget(String target) {
        jParserSelf();
        if (!jParserTarget().equals(target)) throw new JParserException("Incompatible native binding target");
    }

    public long jParserHandle(String target) {
        jParserCheckTarget(target);
        return self;
    }

    public final synchronized NativeBuffer.Scope jParserBufferScope() {
        jParserSelf();
        if (buffers == null) buffers = parent == null ? new NativeBuffer.Scope(this) : parent.jParserBufferScope();
        return buffers;
    }

    private synchronized void invalidate(boolean callbackEnded) {
        if (buffers != null) {
            synchronized (buffers) {
                if (callbackEnded) buffers.expireCallback();
                else buffers.invalidate();
                self = 0;
            }
            buffers = null;
        } else self = 0;
        generation++;
        parent = null;
    }

    /** Called by generated dispatch code, including when a callback throws. */
    public final void jParserExpireBorrow() {
        if (borrowed && parent == null && self != 0) invalidate(true);
    }

    protected void jParserCheckListeners() {}
    protected void jParserDetachListeners() {}

    /** Return the address for the generated destructor, or zero when no deletion is due. */
    protected final long jParserTakeForClose() {
        if (!jParserAlive()) return 0;
        long address = 0;
        if (!borrowed) {
            jParserCheckListeners();
            jParserDetachListeners();
            if (!released) address = jParserHandle(jParserTarget());
        }
        invalidate(false);
        return address;
    }

    protected final boolean jParserOwns() {
        return self != 0 && !borrowed && !released;
    }

    protected final void jParserRelease() {
        if (!jParserOwns()) throw new JParserException("Not an owner");
        if (buffers != null) buffers.invalidate();
        released = true;
    }

    protected final void jParserTake() {
        if (!jParserAlive() || borrowed || !released) throw new JParserException("Cannot claim handle");
        released = false;
    }

    protected final void jParserReset() {
        if (jParserOwns()) throw new JParserException("Live owner");
        invalidate(false);
    }

    protected final void jParserCopy(NativeObject other) {
        if (self != 0 || other == null || !other.jParserAlive()) throw new JParserException("Invalid native copy");
        self = other.jParserHandle(jParserTarget());
        parent = other;
        parentGeneration = other.generation;
        borrowed = true;
    }
}
