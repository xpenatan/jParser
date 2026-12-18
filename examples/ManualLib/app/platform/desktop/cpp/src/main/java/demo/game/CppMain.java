package demo.game;

public final class CppMain {
    public static void main(String[] args) {
        if (!ManualLibApp.run()) throw new IllegalStateException("ManualLib failed");
    }
}
