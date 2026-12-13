package demo.game;

public final class NativeBindingCheck {
    public static void main(String[] args) {
        if (!ManualLibApp.run()) throw new IllegalStateException("Native binding checks failed");
    }
}
