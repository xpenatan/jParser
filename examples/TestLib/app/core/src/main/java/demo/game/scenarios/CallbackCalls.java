package demo.game.scenarios;

import com.github.xpenatan.jparser.api.JParserException;
import demo.testlib.MethodTest;
import demo.testlib.TestLib;
import demo.testlib.IntListener;

public final class CallbackCalls implements IntListener {
    private final MethodTest source;
    private int calls;
    private int last;

    private CallbackCalls(MethodTest source) {
        this.source = source;
    }

    @Override
    public void accept(int value) {
        if (source.value() != value) throw new RuntimeException("Callback re-entry read a different value");
        calls++;
        last = value;
    }

    public static void verify(TestLib api) {
        verifyIndependentListeners(api);
        MethodTest source = api.createMethodTest(1);
        try {
            CallbackCalls first = new CallbackCalls(source);
            CallbackCalls next = new CallbackCalls(source);
            source.listen(first);
            source.notifyValue(-7);
            source.listen(next);
            source.notifyValue(33);
            source.listen(value -> { throw new IllegalArgumentException("callback failure"); });
            try {
                source.notifyValue(16);
                throw new RuntimeException("Synchronous callback failure did not reach the caller");
            } catch (JParserException expected) {
                if (source.value() != 16) throw new RuntimeException("Lost native update before synchronous callback failure");
            }
            try {
                source.notifyFromWorker(17);
                throw new RuntimeException("Callback failure did not reach the caller");
            } catch (JParserException expected) {
                if (source.value() != 17) throw new RuntimeException("Lost native update before callback failure");
            }
            source.listen(next);
            source.notifyValue(34);
            source.listen(null);
            source.notifyValue(35);
            if (first.calls != 1 || first.last != -7 || next.calls != 2 || next.last != 34) {
                throw new RuntimeException("Callback replacement, recovery or removal failed");
            }
        } finally {
            source.dispose();
        }
    }

    private static void verifyIndependentListeners(TestLib api) {
        MethodTest first = api.createMethodTest(10);
        try {
            CallbackCalls firstListener = new CallbackCalls(first);
            first.listen(firstListener);
            MethodTest second = api.createMethodTest(80);
            try {
                CallbackCalls secondListener = new CallbackCalls(second);
                second.listen(secondListener);
                second.notifyFromWorker(81);
                first.notifyValue(11);
                if (firstListener.calls != 1 || firstListener.last != 11
                        || secondListener.calls != 1 || secondListener.last != 81) {
                    throw new RuntimeException("Each native object must notify only its own listener");
                }
            } finally {
                second.dispose();
            }
            first.notifyFromWorker(12);
            if (firstListener.calls != 2 || firstListener.last != 12) {
                throw new RuntimeException("Closing the second object cleared the first listener");
            }
        } finally {
            first.dispose();
        }
    }
}
