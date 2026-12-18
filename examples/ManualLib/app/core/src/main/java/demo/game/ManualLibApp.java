package demo.game;

import com.github.xpenatan.jparser.loader.JParserLibraryLoader;
import demo.manual.MathLibrary;

public final class ManualLibApp {
    public static void main(String[] args) {
        if (!run()) throw new IllegalStateException("ManualLib failed");
    }

    public static boolean run() {
        try {
            JParserLibraryLoader.load("manual");
        } catch (Throwable error) {
            return fail(error);
        }
        return verify();
    }

    public static void runAsync() {
        JParserLibraryLoader.loadAsync("manual", ManualLibApp::verify, ManualLibApp::fail);
    }

    private static boolean verify() {
        try {
            int value = Game.play(new MathLibrary());
            if (value != 42) throw new IllegalStateException("Expected 42, got " + value);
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
