package demo.game;

public final class NativeBindingCheck {
    public static void main(String[] args) {
        if (!TestLibApp.run()) throw new IllegalStateException("Native binding checks failed");
    }
}
