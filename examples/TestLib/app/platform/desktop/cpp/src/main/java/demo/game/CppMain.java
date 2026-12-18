package demo.game;

public final class CppMain {
    public static void main(String[] args) {
        if (!TestLibApp.run()) throw new IllegalStateException("TestLib failed");
    }
}
