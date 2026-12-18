package demo.tools;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Run the actual app binary on an emulator or simulator and check the process and its output. */
public final class RunNativeApp {
    public static void main(String[] args) throws Exception {
        String target = args[0];
        Path executable = Path.of(Files.readString(Path.of(args[1])).trim());
        String output;
        if (target.startsWith("android-")) {
            String adb = adb();
            String remote = "/data/local/tmp/jparser-" + UUID.randomUUID();
            try {
                command(adb, "push", executable.toString(), remote);
                command(adb, "shell", "chmod", "700", remote);
                output = command(adb, "shell", remote);
            } finally {
                command(adb, "shell", "rm", "-f", remote);
            }
        } else if (target.startsWith("ios-simulator-")) {
            output = command("xcrun", "simctl", "spawn", System.getenv().getOrDefault("SIMULATOR_UDID", "booted"), executable.toString());
        } else {
            throw new IllegalArgumentException("Run on an Android device or iOS simulator. Selected " + target);
        }
        System.out.println(executable.getFileName() + " " + target + " cpp " + output.strip());
        var lines = output.lines().map(String::strip).toList();
        if (lines.stream().filter("pass"::equals).count() != 1 || lines.contains("fail")) {
            throw new AssertionError("Expected exactly one pass for " + target);
        }
    }

    private static String adb() {
        for (var key : List.of("ANDROID_HOME", "ANDROID_SDK_ROOT")) {
            if (System.getenv(key) == null) continue;
            Path path = Path.of(System.getenv(key), "platform-tools", File.separatorChar == '\\' ? "adb.exe" : "adb");
            if (Files.isRegularFile(path)) return path.toString();
        }
        return "adb";
    }

    private static String command(String... args) throws Exception {
        var log = Files.createTempFile("jparser-app-", ".log");
        try {
            var process = new ProcessBuilder(args).redirectErrorStream(true).redirectOutput(log.toFile()).start();
            if (!process.waitFor(120, TimeUnit.SECONDS)) {
                process.destroyForcibly().waitFor();
                throw new IOException("Timeout running " + List.of(args) + "\n" + Files.readString(log));
            }
            String text = Files.readString(log);
            if (process.exitValue() != 0) throw new IOException(List.of(args) + " failed\n" + text);
            return text;
        } finally {
            Files.deleteIfExists(log);
        }
    }

    private RunNativeApp() {}
}
