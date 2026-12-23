package com.github.xpenatan.jparser.builder.game;

import java.io.EOFException;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Path;
import java.util.Arrays;

/** Checks the Emscripten dynamic-linking convention without compiling or buffering the module. */
final class WebAssemblyRuntime {
    private static final byte[] DYLINK = { 'd', 'y', 'l', 'i', 'n', 'k', '.', '0' };

    private WebAssemblyRuntime() {}

    static boolean dynamic(Path file) throws IOException {
        try (var in = new RandomAccessFile(file.toFile(), "r")) {
            if (in.readLong() != 0x0061736d01000000L) throw new IOException("Invalid Wasm header in " + file);
            long length = in.length();
            boolean dynamic = false;
            while (in.getFilePointer() < length) {
                boolean first = in.getFilePointer() == 8;
                int id = in.readUnsignedByte();
                long end = sectionEnd(in, length);
                if (id == 0 && isDylink(in, end)) {
                    if (!first) throw new IOException("Duplicate or misplaced dylink.0 in " + file);
                    checkDylink(in, end);
                    dynamic = true;
                }
                in.seek(end);
            }
            return dynamic;
        } catch (EOFException truncated) {
            throw new IOException("Truncated Wasm section in " + file, truncated);
        }
    }

    private static boolean isDylink(RandomAccessFile in, long end) throws IOException {
        long nameEnd = sectionEnd(in, end);
        if (nameEnd - in.getFilePointer() != DYLINK.length) return false;
        byte[] name = new byte[DYLINK.length];
        in.readFully(name);
        return Arrays.equals(name, DYLINK);
    }

    private static void checkDylink(RandomAccessFile in, long end) throws IOException {
        boolean memoryInfo = false;
        while (in.getFilePointer() < end) {
            int id = in.readUnsignedByte();
            long next = sectionEnd(in, end);
            if (id == 1) {
                if (memoryInfo) throw new IOException("Duplicate dylink.0 memory info");
                // Memory size, memory alignment, table size and table alignment.
                for (int i = 0; i < 4; i++) unsigned(in);
                if (in.getFilePointer() != next) throw new IOException("Invalid dylink.0 memory info");
                memoryInfo = true;
            }
            in.seek(next);
        }
        if (!memoryInfo) throw new IOException("Missing dylink.0 memory info");
    }

    private static long sectionEnd(RandomAccessFile in, long limit) throws IOException {
        long size = unsigned(in);
        long end = in.getFilePointer() + size;
        if (end > limit) throw new EOFException();
        return end;
    }

    private static long unsigned(RandomAccessFile in) throws IOException {
        long result = 0;
        for (int i = 0; i < 5; ++i) {
            int value = in.readUnsignedByte();
            if (i == 4 && value > 15) throw new IOException("Invalid Wasm unsigned LEB128");
            result |= (long) (value & 127) << (7 * i);
            if (value < 128) return result;
        }
        throw new IOException("Invalid Wasm unsigned LEB128");
    }
}
