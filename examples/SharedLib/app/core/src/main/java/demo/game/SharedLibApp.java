package demo.game;

import com.github.xpenatan.jparser.loader.JParserLibraryLoader;
import demo.shared.corelib.CoreApi;
import demo.shared.label.LabelApi;
import demo.shared.reader.ReaderApi;
import demo.shared.writer.WriterApi;

public final class SharedLibApp {
    public static void main(String[] args) {
        if (!run()) throw new IllegalStateException("SharedLib failed");
    }

    public static boolean run() {
        try {
            JParserLibraryLoader.load("writer");
            JParserLibraryLoader.load("reader");
            JParserLibraryLoader.load("corelib");
            JParserLibraryLoader.load("label");
        } catch (Throwable error) {
            return fail(error);
        }
        return verify(true, null);
    }

    public static void runAsync() {
        runAsync(null);
    }

    public static void runAsync(Runnable platformCheck) {
        var extensions = new ExtensionLoads(platformCheck);
        JParserLibraryLoader.loadAsync("writer", extensions::ready, extensions::failed);
        JParserLibraryLoader.loadAsync("reader", extensions::ready, extensions::failed);
    }

    private static final class ExtensionLoads {
        private int remaining = 2;
        private final Runnable platformCheck;

        ExtensionLoads(Runnable platformCheck) {
            this.platformCheck = platformCheck;
        }

        synchronized void ready() {
            if (remaining > 0 && --remaining == 0) {
                JParserLibraryLoader.loadAsync("corelib", () ->
                        JParserLibraryLoader.loadAsync("label", () -> verify(false, platformCheck), SharedLibApp::fail),
                        SharedLibApp::fail);
            }
        }

        synchronized void failed(Throwable error) {
            if (remaining > 0) {
                remaining = 0;
                fail(error);
            }
        }
    }

    private static boolean verify(boolean requireSharedHeap, Runnable platformCheck) {
        try {
            var core = new CoreApi();
            var labels = new LabelApi();
            if (requireSharedHeap && !core.memory().sharesMemoryWith(labels.memory()))
                throw new IllegalStateException("Unexpected native memory identity");
            if (platformCheck != null) platformCheck.run();
            int value = Game.play(core, new WriterApi(), new ReaderApi(), labels);
            if (value != 42) throw new IllegalStateException("Expected shared state 42, got " + value);
            System.out.println("pass");
            return true;
        } catch (Throwable error) {
            return fail(error);
        }
    }

    private static boolean fail(Throwable error) {
        System.err.println("fail");
        error.printStackTrace();
        return false;
    }
}
