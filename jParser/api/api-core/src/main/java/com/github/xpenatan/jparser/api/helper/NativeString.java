package com.github.xpenatan.jparser.api.helper;

import com.github.xpenatan.jparser.api.NativeMemory;
import java.nio.charset.StandardCharsets;

/** UTF-8 storage, including a trailing NUL byte. */
public final class NativeString extends NativeMemory.Storage {
    public NativeString(NativeMemory memory, String value) {
        super(memory, 1, 0);
        set(value);
    }

    public synchronized void set(String value) {
        byte[] utf8 = value.getBytes(StandardCharsets.UTF_8);
        resizeStorage(utf8.length + 1);
        for (int i = 0; i < utf8.length; i++) store(i, utf8[i]);
        store(utf8.length, 0);
    }

    public synchronized String value() {
        byte[] utf8 = new byte[length() - 1];
        for (int i = 0; i < utf8.length; i++) utf8[i] = (byte)load(i);
        return new String(utf8, StandardCharsets.UTF_8);
    }
}
