package demo.tools;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Install a debug APK, launch its activity and accept only the result of this invocation. */
final class AndroidCheck {
    public static void main(String[] args) throws Exception {
        String example = args[0];
        String abi = args[1];
        String id = "com.github.xpenatan.jparser.examples." + example.toLowerCase(Locale.ROOT);
        String run = UUID.randomUUID().toString();
        Path apk = AndroidBinaryCheck.apk(Path.of(args[2]), abi);
        adb("install", "-r", "-t", apk.toString());
        String start = adb("shell", "am", "start", "-W", "-S", "-n", id + "/demo.android.MainActivity", "--es", "run", run);
        if (!start.contains("Status: ok")) throw new AssertionError(start);
        String expected = run + " " + example + " jni pass";
        for (int i = 0; i < 60; ++i) {
            String log = adb("logcat", "-d", "-s", "-v", "raw", "JParserChecks:I");
            var results = log.lines().filter(line -> line.startsWith(run + " ")).toList();
            if (results.equals(List.of(expected))) {
                System.out.println(example + " android-" + abi + " jni pass");
                return;
            }
            if (!results.isEmpty()) break;
            Thread.sleep(500);
        }
        String diagnostics = adb("logcat", "-d", "-t", "150", "-s", "JParserChecks:I", "System.err:W", "AndroidRuntime:E", "libc:F");
        throw new AssertionError("Missing or unsuccessful Android result for " + example + " " + run + "\n" + diagnostics);
    }

    private static String adb(String... arguments) throws Exception {
        var command = new ArrayList<String>();
        String home = System.getenv("ANDROID_HOME");
        if (home == null) home = System.getenv("ANDROID_SDK_ROOT");
        command.add(home == null ? "adb" : Path.of(home, "platform-tools", File.separatorChar == '\\' ? "adb.exe" : "adb").toString());
        command.addAll(List.of(arguments));
        Path log = Files.createTempFile("jparser-android-", ".log");
        try {
            var process = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile()).start();
            if (!process.waitFor(120, TimeUnit.SECONDS)) {
                process.destroyForcibly().waitFor();
                throw new IOException("Timed out running " + command);
            }
            String text = Files.readString(log);
            if (process.exitValue() != 0) throw new IOException(command + " failed\n" + text);
            return text;
        } finally {
            Files.deleteIfExists(log);
        }
    }
}
