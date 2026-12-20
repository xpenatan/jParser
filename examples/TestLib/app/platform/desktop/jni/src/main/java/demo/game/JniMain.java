package demo.game;

public final class JniMain {
    public static void main(String[] args) throws java.io.IOException {
        if (args.length != 0) {
            TestLibBenchmarks.run("jni", args, null);
            return;
        }
        if (!TestLibApp.run()) System.exit(1);
    }
}
