package demo.tools;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

/** Check the actual ELF files before accepting a classifier directory or an APK. */
final class AndroidBinaryCheck {
    public static void main(String[] args) throws IOException {
        String example = args[0];
        String abi = args[1];
        Path executable = Path.of(Files.readString(Path.of(args[2])).strip());
        try (var input = Files.newInputStream(executable)) {
            verifyElf(input, executable.toString(), abi);
        }
        apk(Path.of(args[3]), abi);
        System.out.println(example + " android-" + abi + " executable and APK architectures pass");
    }

    static Path apk(Path directory, String abi) throws IOException {
        Path apk;
        try (var files = Files.list(directory)) {
            var apks = files.filter(file -> file.toString().endsWith(".apk")).toList();
            if (apks.size() != 1) throw new AssertionError("Expected a single debug APK, found " + apks);
            apk = apks.get(0);
        }
        try (var zip = new ZipFile(apk.toFile())) {
            var libraries = zip.stream().filter(entry -> entry.getName().endsWith(".so")).toList();
            if (libraries.isEmpty()) throw new AssertionError("No JNI libraries in " + apk);
            for (var entry : libraries) {
                if (!entry.getName().startsWith("lib/" + abi + "/"))
                    throw new AssertionError("Unexpected ABI in " + apk + " for " + entry.getName());
                try (var input = zip.getInputStream(entry)) {
                    verifyElf(input, entry.getName(), abi);
                }
            }
        }
        return apk;
    }

    private static void verifyElf(InputStream input, String name, String expected) throws IOException {
        byte[] header = input.readNBytes(20);
        if (header.length != 20 || header[0] != 0x7f || header[1] != 'E' || header[2] != 'L'
                || header[3] != 'F' || header[5] != 1) throw new AssertionError("Invalid Android ELF file " + name);
        // ELF e_machine is a little-endian half word at byte 18. EI_CLASS selects 32 or 64 bits.
        int machine = (header[18] & 255) | ((header[19] & 255) << 8);
        String actual = switch (machine) {
            case 3 -> "x86";
            case 40 -> "armeabi-v7a";
            case 62 -> "x86_64";
            case 183 -> "arm64-v8a";
            default -> throw new AssertionError("Unknown ELF machine " + machine + " in " + name);
        };
        int width = machine == 3 || machine == 40 ? 1 : 2;
        if (header[4] != width || !expected.equals(actual)) {
            throw new AssertionError(name + " expected " + expected + ", found " + actual + " with ELF class " + header[4]);
        }
    }
}
