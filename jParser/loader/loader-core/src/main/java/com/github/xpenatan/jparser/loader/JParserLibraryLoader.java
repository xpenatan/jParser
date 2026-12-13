package com.github.xpenatan.jparser.loader;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.util.Properties;
import java.util.function.Consumer;

/** Loads a packaged jParser library by the logical name configured by its builder. */
public final class JParserLibraryLoader {
    private JParserLibraryLoader() {}

    /** Opens the binding and checks its ABI on the calling thread. */
    public static void load(String library) {
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        if (loader == null) loader = JParserLibraryLoader.class.getClassLoader();
        String resource = "META-INF/jparser/libraries/" + library + ".properties";
        var marker = new Properties();
        try (var input = loader.getResourceAsStream(resource)) {
            if (input == null) throw new IllegalArgumentException("Unknown jParser library: " + library);
            marker.load(input);
        } catch (IOException error) {
            throw new UncheckedIOException("Reading jParser library " + library, error);
        }
        String facade = marker.getProperty("facade");
        if (facade == null) throw new IllegalStateException("Missing facade in " + resource + ". Regenerate the library bindings.");
        try {
            // The facade initializes the binding in its own class loader, including its JNI or FFM ABI check.
            Class.forName(facade, false, loader).getConstructor().newInstance();
        } catch (InvocationTargetException error) {
            Throwable cause = error.getCause();
            if (cause instanceof Error fatal) throw fatal;
            if (cause instanceof RuntimeException failure) throw failure;
            throw new IllegalStateException("Loading jParser library " + library, cause);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot open " + facade + " for jParser library " + library, error);
        }
    }

    /** Runs the load and its completion callback on a worker thread. */
    public static void loadAsync(String library, Runnable ready, Consumer<Throwable> failed) {
        new Thread(() -> {
            try {
                load(library);
            } catch (Throwable error) {
                failed.accept(error);
                return;
            }
            ready.run();
        }, "jParser-load-" + library).start();
    }
}
