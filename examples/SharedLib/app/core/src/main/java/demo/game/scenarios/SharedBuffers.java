package demo.game.scenarios;

import com.github.xpenatan.jparser.api.NativeBuffer;
import demo.shared.corelib.CoreApi;
import demo.shared.label.LabelApi;
import demo.shared.reader.ReaderApi;
import demo.shared.writer.WriterApi;

public final class SharedBuffers {
    private SharedBuffers() {}

    public static void verify(CoreApi core, WriterApi writers, ReaderApi reader, LabelApi labels) {
        NativeBuffer expired;
        try (var state = core.create(0)) {
            var all = state.dataBuffer();
            var slice = all.slice(4, 4);
            if (all.byteSize() != 8 || writers.stamp(slice) != state.data() + 4)
                throw new RuntimeException("Writer received a different native address");
            if (state.readByte(4) != 89 || reader.firstByte(slice.asReadOnly()) != 89)
                throw new RuntimeException("Shared bytes did not change in place");
            if (reader.firstByte(all.slice(8, 0)) != -1) throw new RuntimeException("Empty slice");
            try {
                all.slice(5, 4);
                throw new RuntimeException("Out-of-range slice");
            } catch (IndexOutOfBoundsException expected) {}
            try {
                writers.stamp(slice.asReadOnly());
                throw new RuntimeException("Write through read-only view");
            } catch (IllegalArgumentException expected) {}
            try (var lease = slice.borrow(core.memory(), false)) {
                try {
                    state.resizeBytes(32);
                    throw new RuntimeException("Resize during native borrow");
                } catch (IllegalStateException expected) {}
            }
            state.resizeBytes(32);
            expectExpired(reader, slice);
            var frame = state.dataBuffer();
            state.native_invalidateBuffers();
            expectExpired(reader, frame);
            expired = state.dataBuffer();
        }
        expectExpired(reader, expired);

        try (var bytes = core.memory().bytes(8)) {
            bytes.set(4, (byte)5);
            bytes.set(7, (byte)8);
            var slice = bytes.bytes().slice(4, 4);
            if (writers.stamp(slice) == 0 || bytes.get(4) != 89 || reader.firstByte(slice) != 89)
                throw new RuntimeException("Shared runtime allocation");
            if (core.memory().sharesMemoryWith(labels.memory())) {
                if (labels.firstByte(slice) != 89) throw new RuntimeException("Independent native library");
            } else {
                try {
                    labels.firstByte(slice);
                    throw new RuntimeException("Independent Wasm heap accepted a foreign address");
                } catch (IllegalArgumentException expected) {}
            }
            bytes.resize(64);
            expectExpired(reader, slice);
        }
    }

    private static void expectExpired(ReaderApi reader, NativeBuffer bytes) {
        try {
            reader.firstByte(bytes);
            throw new RuntimeException("Stale buffer accepted");
        } catch (IllegalStateException expected) {}
    }
}
