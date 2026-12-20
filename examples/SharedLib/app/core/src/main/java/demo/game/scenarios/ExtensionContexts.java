package demo.game.scenarios;

import com.github.xpenatan.jparser.api.JParserException;
import demo.shared.corelib.CoreApi;
import demo.shared.corelib.State;
import demo.shared.reader.ReaderApi;
import demo.shared.writer.Writer;
import demo.shared.writer.WriterApi;

public final class ExtensionContexts {
    private ExtensionContexts() {
    }

    public static void verify(CoreApi core, WriterApi writers, ReaderApi reader) {
        expectNoContext(core, reader);
        State first = core.create(5);
        try {
            long firstId = core.current();
            State second = core.create(20);
            try {
                Writer writer = writers.create();
                try {
                    if (firstId == core.current() || reader.read() != 20) throw new RuntimeException("Reader missed new context");
                    if (writer.write(first, 99) != 0 || first.get() != 5 || second.get() != 20) {
                        throw new RuntimeException("Writer modified an inactive context");
                    }
                    write(core, writers, second, 21);
                    if (reader.read() != 21) throw new RuntimeException("Reader missed write after extension disposal");
                    first.activate();
                    if (core.current() != firstId || reader.read() != 5) throw new RuntimeException("Core switch missed by reader");
                    writer.write(first, -9);
                    if (reader.read() != -9 || second.get() != 21) throw new RuntimeException("Core contexts share value storage");
                } finally {
                    writer.dispose();
                }
            } finally {
                second.dispose();
            }
            if (reader.read() != -9) throw new RuntimeException("Disposing the inactive context cleared the active one");
        } finally {
            first.dispose();
        }
        expectNoContext(core, reader);
    }

    public static void write(CoreApi core, WriterApi writers, State state, int value) {
        Writer writer = writers.create();
        try {
            long written = writer.write(state, value);
            if (written == 0 || written != core.current() || state.get() != value) {
                throw new RuntimeException("Writer and core did not use the same context");
            }
        } finally {
            writer.dispose();
        }
    }

    private static void expectNoContext(CoreApi core, ReaderApi reader) {
        if (core.current() != 0) throw new RuntimeException("Unexpected active core context");
        try {
            reader.read();
            throw new RuntimeException("Reader accepted a missing core context");
        } catch (JParserException expected) {
            // The extension reports the missing core through its own binding.
        }
    }
}
