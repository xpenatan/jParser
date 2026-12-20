package demo.game;

import com.github.xpenatan.jparser.loader.JParserLibraryLoader;
import demo.testlib.TestLib;

public final class TestLibApp {
    public static void main(String[] args) {
        if (!run()) throw new IllegalStateException("TestLib failed");
    }

    public static boolean run() {
        return run(null);
    }

    public static boolean run(Runnable platformChecks) {
        try {
            JParserLibraryLoader.load("testlib");
            if (platformChecks != null) platformChecks.run();
        } catch (Throwable error) {
            return fail(error);
        }
        return verify();
    }

    public static void runAsync() {
        JParserLibraryLoader.loadAsync("testlib", TestLibApp::verify, TestLibApp::fail);
    }

    private static boolean verify() {
        try {
            Game.verify(new TestLib());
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
