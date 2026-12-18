package demo.game;

import com.github.xpenatan.jparser.loader.JParserLibraryLoader;
import demo.testlib.TestLib;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

/** Exercises mobile dispatch on the host JVM using the real JNI binary and no desktop runtime JAR. */
public final class MobileLoaderCheck {
    public static void main(String[] args) throws Exception {
        if (args[0].equals("missing")) checkUnknownName();
        if (args[0].equals("ios")) {
            System.load(args[1]); // Stand in for symbols linked into the iOS executable.
            System.setProperty("os.name", "iOS Simulator");
        } else {
            System.setProperty("java.runtime.name", "Android Runtime");
        }
        Thread caller = Thread.currentThread();
        var result = new CompletableFuture<TestLib>();
        JParserLibraryLoader.loadAsync("testlib", () -> {
            if (Thread.currentThread() == caller) result.completeExceptionally(new AssertionError("Loaded inline"));
            else result.complete(new TestLib());
        }, result::completeExceptionally);
        if (args[0].equals("missing")) {
            try {
                result.get(10, TimeUnit.SECONDS);
                throw new AssertionError("Missing library loaded asynchronously");
            } catch (ExecutionException expected) {
                if (!(expected.getCause() instanceof UnsatisfiedLinkError)) throw expected;
            }
            try {
                JParserLibraryLoader.load("testlib");
                throw new AssertionError("Missing library loaded synchronously");
            } catch (UnsatisfiedLinkError expected) {
                System.out.println("Missing packaged library reported in both loading modes");
            }
        } else {
            Game.verify(result.get(10, TimeUnit.SECONDS));
            if (!TestLibApp.run()) throw new AssertionError("Synchronous mobile example failed");
            System.out.println(args[0] + " loader passed in both modes on the host JVM");
        }
    }

    private static void checkUnknownName() throws Exception {
        String name = "unregistered";
        try {
            JParserLibraryLoader.load(name);
            throw new AssertionError("Unknown library loaded synchronously");
        } catch (IllegalArgumentException expected) {
            if (!expected.getMessage().contains(name)) throw expected;
        }
        var failure = new CompletableFuture<Throwable>();
        JParserLibraryLoader.loadAsync(name, () -> failure.complete(null), failure::complete);
        Throwable error = failure.get(10, TimeUnit.SECONDS);
        if (!(error instanceof IllegalArgumentException) || !error.getMessage().contains(name)) {
            throw new AssertionError("Expected an unknown-library diagnostic", error);
        }
    }
}
