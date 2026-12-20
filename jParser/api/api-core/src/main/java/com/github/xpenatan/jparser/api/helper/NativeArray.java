package com.github.xpenatan.jparser.api.helper;

import com.github.xpenatan.jparser.api.JParserException;
import com.github.xpenatan.jparser.api.NativeMemory;

/** Contiguous native elements. Resizing invalidates previously borrowed byte ranges. */
public abstract class NativeArray extends NativeMemory.Storage {
    protected NativeArray(NativeMemory memory, int width, int size) { super(memory, width, size); }
    public final int size() { return length(); }
    public final void resize(int size) { resizeStorage(size); }

    protected final void range(int src, int srcSize, int dest, int destSize, int length) {
        if (src < 0 || dest < 0 || length < 0 || src > srcSize - length || dest > destSize - length)
            throw new JParserException("Array copy");
    }
}
