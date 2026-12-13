package demo.game;

public final class JniMain {
    public static void main(String[] args) {
        if (!SharedLibApp.run()) System.exit(1);
    }
}
