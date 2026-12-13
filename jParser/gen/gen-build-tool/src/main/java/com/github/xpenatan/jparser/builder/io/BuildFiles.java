package com.github.xpenatan.jparser.builder.io;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Collection;
import java.util.Comparator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Publishes complete output trees and serializes access to persistent build workspaces. */
public final class BuildFiles {
    private BuildFiles() {}

    @FunctionalInterface
    public interface IOAction<T> { T run() throws IOException; }

    @FunctionalInterface
    public interface DirectoryWriter { void write(File directory) throws IOException; }

    @FunctionalInterface
    public interface DirectoryAction<T> { T run(File directory) throws IOException; }

    public static <T> T io(IOAction<T> action) {
        try { return action.run(); }
        catch (IOException failure) { throw new UncheckedIOException(failure); }
    }

    private static final class Guard { int users; }
    private static final Map<Path, Guard> guards = new ConcurrentHashMap<>();

    public static <T> T exclusive(File lockFile, IOAction<T> action) {
        return io(() -> {
            Path key = lockFile.getCanonicalFile().toPath();
            Files.createDirectories(key.getParent());
            Guard guard = guards.compute(key, (unused, current) -> {
                Guard selected = current == null ? new Guard() : current;
                selected.users++;
                return selected;
            });
            try {
                synchronized (guard) {
                    try (var channel = FileChannel.open(key, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                         var lock = channel.lock()) {
                        return action.run();
                    }
                }
            } finally {
                guards.compute(key, (unused, current) -> --current.users == 0 ? null : current);
            }
        });
    }

    public static void protectInputs(File destination, Collection<? extends File> inputs) {
        io(() -> {
            var output = destination.getCanonicalFile().toPath();
            for (var input : inputs) {
                if (input.getCanonicalFile().toPath().startsWith(output)) {
                    throw new IllegalArgumentException("Output directory " + destination + " would replace a build input");
                }
            }
            return null;
        });
    }

    public static File publish(File destination, DirectoryWriter writer) {
        return publish(destination, false, writer);
    }

    public static File publish(File destination, boolean reuseIdentical, DirectoryWriter writer) {
        return io(() -> {
            Path target = destination.toPath().toAbsolutePath().normalize();
            if (target.getParent() == null) throw new IllegalArgumentException("Expected an output directory, got " + target);
            Files.createDirectories(target.getParent());
            var scratch = Files.createTempDirectory(target.getParent(), ".jparser-");
            var previous = scratch.resolve("previous");
            try {
                var next = Files.createDirectory(scratch.resolve("next"));
                writer.write(next.toFile());
                exclusive(target.resolveSibling("." + target.getFileName() + ".jparser.lock").toFile(), () -> {
                    if (reuseIdentical && sameFiles(next, target)) return null;
                    boolean replace = Files.exists(target, LinkOption.NOFOLLOW_LINKS);
                    if (replace) Files.move(target, previous);
                    try { Files.move(next, target); }
                    catch (IOException | RuntimeException failure) {
                        if (replace) Files.move(previous, target);
                        throw failure;
                    }
                    return null;
                });
                deleteTree(previous);
                return target.toFile();
            } finally {
                // Keep the last successful output for recovery if restoration failed.
                if (!Files.exists(previous, LinkOption.NOFOLLOW_LINKS)) deleteTree(scratch);
            }
        });
    }

    public static <T> T temporary(DirectoryAction<T> action) {
        return io(() -> {
            Path scratch = Files.createTempDirectory("jparser-");
            try { return action.run(scratch.toFile()); }
            finally { deleteTree(scratch); }
        });
    }

    private static boolean sameFiles(Path next, Path target) throws IOException {
        if (!Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)) return false;
        try (var staged = Files.walk(next); var installed = Files.walk(target)) {
            var sources = staged.toList();
            if (installed.count() != sources.size()) return false;
            for (var source : sources) {
                Path other = target.resolve(next.relativize(source));
                if (Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS)) {
                    if (!Files.isDirectory(other, LinkOption.NOFOLLOW_LINKS)) return false;
                } else if (!Files.isRegularFile(other, LinkOption.NOFOLLOW_LINKS) || Files.mismatch(source, other) != -1) return false;
            }
            return true;
        }
    }

    private static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return;
        try (var tree = Files.walk(root)) {
            for (var path : tree.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
        }
    }

    public static void copyTree(Path source, Path target) throws IOException {
        try (var tree = Files.walk(source)) {
            for (var path : tree.toList()) {
                var destination = target.resolve(source.relativize(path));
                if (Files.isDirectory(path)) Files.createDirectories(destination);
                else Files.copy(path, destination);
            }
        }
    }
}
