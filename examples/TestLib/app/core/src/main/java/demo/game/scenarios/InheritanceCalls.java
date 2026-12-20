package demo.game.scenarios;

import com.github.xpenatan.jparser.api.JParserException;
import demo.testlib.TestBase;
import demo.testlib.TestDerived;
import demo.testlib.TestLib;

public final class InheritanceCalls {
    public static void verify(TestLib api) {
        TestDerived other = api.createTestDerived(4);
        try {
            int bases = api.baseDestroyed();
            int children = api.derivedDestroyed();
            TestBase view;
            TestDerived child = api.createTestDerived(7);
            try {
                TestBase parent = child;
                view = child.asBase();
                long address = api.getPointer(parent);
                check(address != 0 && address == api.getPointer(view), "base pointer identity");
                check(address != api.getPointer(other) && api.getPointer(null) == 0, "independent and null pointers");
                try {
                    child.jParserHandle("incompatible-backend");
                    throw new RuntimeException("accepted incompatible backend");
                } catch (JParserException expected) {}
                child.add(3);
                check(child.value() == 10 && view.value() == 10, "view did not track changes");
                check(parent.score() == 20 && view.score() == 20 && api.readScore(view) == 20, "virtual dispatch");
                check(child.offset(1) == 11 && child.offset(1, 2) == 13, "inherited overload");
                check(api.sumScores(new TestBase[]{view, null, other, child}) == 48, "base pointer array");
                check(api.sumScores(new TestBase[0]) == 0, "empty base pointer array");
                child.dispose();
                child.dispose();
                check(!child.jParserAlive() && !view.jParserAlive(), "borrowed view survived disposal");
                try {
                    child.add(1);
                    throw new RuntimeException("method on disposed child");
                } catch (JParserException expected) {}
                try {
                    api.getPointer(view);
                    throw new RuntimeException("pointer from expired view");
                } catch (JParserException expected) {}
            } finally {
                child.dispose();
            }
            check(api.baseDestroyed() == bases + 1 && api.derivedDestroyed() == children + 1, "destructor counts");
            check(other.score() == 8, "independent instance lifetime");
        } finally {
            other.dispose();
        }
    }

    private static void check(boolean valid, String reason) {
        if (!valid) throw new IllegalStateException(reason);
    }

    private InheritanceCalls() {}
}
