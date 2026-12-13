package com.github.xpenatan.jparser.builder.io;

import java.io.IOException;
import java.util.List;
import java.util.Map;

public final class BuildProcess {
    private BuildProcess() {}

    public static void run(List<String> arguments, Map<String, String> environment) throws IOException {
        var builder = new ProcessBuilder(arguments).redirectErrorStream(true);
        builder.environment().putAll(environment);
        var process = builder.start();
        try (var output = process.getInputStream()) {
            output.transferTo(System.out);
            int code = process.waitFor();
            if (code != 0) throw new IllegalStateException(arguments.get(0) + " exited with " + code + " while running "
                    + String.join(" ", arguments.subList(0, Math.min(3, arguments.size()))));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while running " + arguments.get(0), interrupted);
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }
}
