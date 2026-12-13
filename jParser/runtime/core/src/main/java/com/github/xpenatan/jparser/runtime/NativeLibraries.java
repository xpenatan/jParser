package com.github.xpenatan.jparser.runtime;

import com.github.xpenatan.jparser.api.NativePlatform;
import com.github.xpenatan.jparser.loader.NativeLibraryLoader;

/** JVM entry points used by generated JNI and FFM adapters. */
public final class NativeLibraries {
    private NativeLibraries() {
    }

    public static void load(Class<?> anchor, String library, boolean jni) {
        NativeLibraryLoader.load(anchor, library, jni);
    }

    /** The adapter supplies its caller-sensitive System.load so native methods resolve in its class loader. */
    public static void load(Class<?> anchor, String library, boolean jni, java.util.function.Consumer<String> loadBinary) {
        NativeLibraryLoader.load(anchor, library, jni, loadBinary);
    }

    public static String platform() {
        return NativePlatform.current();
    }

    /** Uses the adapter's class loader for both a desktop file and an Android packaged library. */
    public static void loadJni(Class<?> anchor, String library, java.util.function.Consumer<String> loadFile,
                               java.util.function.Consumer<String> loadByName) {
        NativeLibraryLoader.loadJni(anchor, library, loadFile, loadByName);
    }

}
