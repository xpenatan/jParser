package com.github.xpenatan.jparser.web;

import static com.github.xpenatan.jparser.generator.Sources.*;
import com.github.xpenatan.jparser.model.Recipe;

final class WebListeners {
    static void append(Recipe r,StringBuilder java) {
        String p = "module._"+r.listenerPrefix();
        java.append("""
                    @JSFunctor
                    private interface Handler extends JSObject { int accept(int value); }

                    public static long retainListener(IntListener callback) {
                        return Long.parseLong(register(module(), value -> {
                            try { callback.accept(value); return 0; } catch (Throwable error) { return -1; }
                        }));
                    }

                    public static int listenerCurrent(long handle) { return current(module(), Long.toString(handle)); }

                    public static void releaseListener(long handle) { release(module(), Long.toString(handle)); }

                """);
        // The value follows the context, which takes one i64 argument in Wasm or two i32 arguments in wasm2js.
        WebBytes.method(java,"String register(JSObject module, Handler handler)","handler","""
                var ptr = module.addFunction(function() { return handler(arguments[arguments.length - 1]); }, 'iji');
                var handle = @create(ptr,BigInt(ptr));
                if (handle === 0n) module.removeFunction(ptr);
                return handle.toString();""".replace("@",p));
        WebBytes.method(java,"int current(JSObject module, String value)","value","return "+p+"current(BigInt(value));");
        WebBytes.method(java,"void release(JSObject module, String value)","value","module.removeFunction(Number("+p+"release(BigInt(value))));");
    }
    private WebListeners() {}
}
