package com.github.xpenatan.jparser.loader;

import com.github.xpenatan.jparser.loader.web.WebLibrary;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.ServiceLoader;
import java.util.function.Consumer;
import org.teavm.classlib.PlatformDetector;
import org.teavm.jso.JSBody;
import org.teavm.jso.JSClass;
import org.teavm.jso.JSFunctor;
import org.teavm.jso.JSMethod;
import org.teavm.jso.JSModule;
import org.teavm.jso.JSObject;
import org.teavm.jso.typedarrays.Uint8Array;

/** Opens a named jParser Wasm module and its prerequisites on the browser event loop. */
public final class JParserLibraryLoader {
    private static boolean initialized;

    private JParserLibraryLoader() {
    }

    public static void load(String library) {
        throw new UnsupportedOperationException("Use loadAsync on web");
    }

    public static void loadAsync(String library, Runnable ready, Consumer<Throwable> failed) {
        try {
            if (!initialized) {
                if (!hasLauncher()) {
                    install();
                    for (WebLibrary binding : ServiceLoader.load(WebLibrary.class)) binding.register();
                }
                if (PlatformDetector.isWebAssemblyGC()) attach(Memory.get(), JParserLibraryLoader::reserve);
                initialized = true;
            }
            open(library, ready::run, message -> failed.accept(new IllegalStateException(message)));
        } catch (Throwable error) {
            failed.accept(error);
        }
    }

    // Wasm GC imports this exact object as env.memory. JSO reads it as an externref.
    @JSModule("env")
    @JSClass(name = "memory")
    public static abstract class Memory implements JSObject {
        @JSMethod("valueOf")
        public static native JSObject get();

    }

    // The host owns its regions until page shutdown. emmalloc reuses freed blocks.
    private static final ArrayList<ByteBuffer> regions = new ArrayList<>();

    private static int reserve(int bytes) {
        ByteBuffer region = ByteBuffer.allocateDirect(bytes);
        regions.add(region);
        return Uint8Array.fromJavaBuffer(region).getByteOffset();
    }

    @JSFunctor
    private interface Allocator extends JSObject {
        int allocate(int size);

    }

    @JSFunctor
    private interface Ready extends JSObject {
        void run();

    }

    @JSFunctor
    private interface Failure extends JSObject {
        void accept(String message);

    }

    @JSBody(script = "return typeof globalThis.jpLoad === 'function' && typeof globalThis.jpOpen === 'function';")
    private static native boolean hasLauncher();

    @JSBody(script = LoaderScript.SOURCE)
    private static native void install();

    @JSBody(params = {"memory", "reserve"}, script = """
            if (!(memory instanceof WebAssembly.Memory)) throw new Error("Expected TeaVM Wasm GC memory");
            globalThis.jpTeaVM = {memory, reserve};
            """)
    private static native void attach(JSObject memory, Allocator reserve);

    @JSBody(params = {"library", "ready", "failed"}, script = """
            globalThis.jpOpen(library).then(function() { ready(); }, function(error) { failed(String(error)); });
            """)
    private static native void open(String library, Ready ready, Failure failed);

}
