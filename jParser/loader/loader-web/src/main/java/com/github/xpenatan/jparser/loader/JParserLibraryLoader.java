package com.github.xpenatan.jparser.loader;

import java.util.function.Consumer;
import org.teavm.jso.JSBody;
import org.teavm.jso.JSFunctor;
import org.teavm.jso.JSObject;

/** Opens a named jParser Wasm module and its prerequisites on the browser event loop. */
public final class JParserLibraryLoader {
    private JParserLibraryLoader() {}

    public static void load(String library) {
        throw new UnsupportedOperationException("Use loadAsync on web");
    }

    public static void loadAsync(String library, Runnable ready, Consumer<Throwable> failed) {
        open(library, ready::run, message -> failed.accept(new IllegalStateException(message)));
    }

    @JSFunctor
    private interface Ready extends JSObject { void run(); }

    @JSFunctor
    private interface Failure extends JSObject { void accept(String message); }

    @JSBody(params = {"library", "ready", "failed"}, script = """
            var request = typeof globalThis.jpOpen === 'function'
                ? globalThis.jpOpen(library) : Promise.reject(new Error('Missing jParser web library ' + library));
            request.then(function() { ready(); }, function(error) { failed(String(error)); });
            """)
    private static native void open(String library, Ready ready, Failure failed);
}
