package demo.game;

import com.github.xpenatan.jparser.api.JParserException;
import demo.manual.MathLibrary;

public final class Game {
    public static int play(MathLibrary math) {
        if (math.major() != 2 || math.sum(40L, 2L) != 42L) {
            throw new IllegalStateException("Binding override failed");
        }
        if (math.scaled(21) != 42) {
            throw new IllegalStateException("Custom helper returned the wrong value");
        }
        try {
            math.scaled(Integer.MAX_VALUE);
            throw new RuntimeException("The custom C++ body accepted an overflowing result");
        } catch (JParserException expected) {
            if (!expected.getMessage().contains("ManualMath.scaled")) throw expected;
            if (math.scaled(-21) != -42) {
                throw new IllegalStateException("The custom C++ body failed after an overflow");
            }
        }
        long bits = 0x8123456789ABCDEFL;
        if (math.echoBits(bits) != bits) {
            throw new IllegalStateException("64-bit native round trip failed");
        }
        return math.sum(40, 2);
    }

}
