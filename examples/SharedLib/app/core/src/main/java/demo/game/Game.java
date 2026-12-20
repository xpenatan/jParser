package demo.game;

import demo.game.scenarios.ExtensionContexts;
import demo.game.scenarios.SharedBuffers;
import demo.shared.corelib.CoreApi;
import demo.shared.corelib.State;
import demo.shared.label.Label;
import demo.shared.label.LabelApi;
import demo.shared.reader.ReaderApi;
import demo.shared.writer.WriterApi;

public final class Game {
    public static int play(CoreApi core, WriterApi writers, ReaderApi reader, LabelApi labels) {
        SharedBuffers.verify(core, writers, reader, labels);
        ExtensionContexts.verify(core, writers, reader);
        State state = core.create(40);
        try {
            Label label = labels.create(7);
            try {
                ExtensionContexts.write(core, writers, state, 42);
                if (label.get() != 7) {
                    throw new IllegalStateException("Unrelated native handle changed");
                }
                return reader.read();
            } finally {
                label.dispose();
            }
        } finally {
            state.dispose();
        }
    }

}
