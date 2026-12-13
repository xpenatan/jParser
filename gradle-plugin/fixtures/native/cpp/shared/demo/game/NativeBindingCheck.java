package demo.game;

public final class NativeBindingCheck {
    public static void main(String[] args) {
        if (!SharedLibApp.run()) throw new IllegalStateException("Native binding checks failed");
    }
}
