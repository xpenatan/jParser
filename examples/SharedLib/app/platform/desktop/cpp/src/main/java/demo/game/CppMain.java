package demo.game;

public final class CppMain {
    public static void main(String[] args) {
        if (!SharedLibApp.run()) throw new IllegalStateException("SharedLib failed");
    }
}
