package com.github.xpenatan.jparser.builder.sdk;

import com.github.xpenatan.jparser.api.NativePlatform;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.zip.ZipFile;

public final class NativeSdkArchives {
    private NativeSdkArchives() {}

    public static List<NativeSdk> unpack(Collection<? extends File> archives, File directory, String linkage) throws IOException {
        return unpack(archives, directory, linkage, Map.of());
    }

    public static List<NativeSdk> unpack(Collection<? extends File> archives, File directory, String linkage,
                                          Map<String, String> overrides) throws IOException {
        return unpack(archives, directory, linkage, overrides, NativePlatform.current());
    }

    public static List<NativeSdk> unpack(Collection<? extends File> archives, File directory, String linkage,
                                         Map<String, String> overrides, String targetPlatform) throws IOException {
        var result = new ArrayList<NativeSdk>();
        var names = new HashSet<String>();
        for (var archive : archives.stream().sorted(Comparator.comparing(File::getName)).toList()) {
            try (var zip = new ZipFile(archive)) {
                var metadata = zip.getEntry("sdk.properties");
                if (metadata == null) throw new IllegalArgumentException("Missing SDK metadata in " + archive);
                var info = new Properties();
                try (var input = zip.getInputStream(metadata)) { info.load(input); }
                String name = info.getProperty("name", "");
                if (!name.matches("[A-Za-z_][A-Za-z_0-9]*") || !names.add(name)) {
                    throw new IllegalArgumentException("Invalid or duplicate SDK " + name);
                }
                String expected = overrides.getOrDefault(name, linkage);
                String platform = info.getProperty("platform");
                if (!targetPlatform.equals(platform) || !expected.equals(info.getProperty("linkage"))) {
                    throw new IllegalArgumentException("Incompatible " + name + " SDK " + platform + "/" + info.getProperty("linkage")
                            + ", requested " + targetPlatform + "/" + expected);
                }
                Path root = directory.toPath().resolve(name).toAbsolutePath().normalize();
                extract(zip, root, false);
                result.add(readSdk(name, root, platform, expected, info, archive));
            }
        }
        return result;
    }

    public static void unpackHeaders(Collection<? extends File> archives, File directory) throws IOException {
        var root = directory.toPath().toAbsolutePath().normalize();
        for (var archive : archives) {
            try (var zip = new ZipFile(archive)) { extract(zip, root, true); }
        }
    }

    private static void extract(ZipFile zip, Path root, boolean headersOnly) throws IOException {
        var allowed = headersOnly ? root.resolve("include") : root;
        for (var entries = zip.entries(); entries.hasMoreElements();) {
            var entry = entries.nextElement();
            String name = entry.getName();
            if (entry.isDirectory() || name.startsWith("META-INF/") || (headersOnly && !name.startsWith("include/"))) continue;
            var target = root.resolve(name).normalize();
            if (!target.startsWith(allowed)) throw new IOException("Invalid SDK path " + name);
            Files.createDirectories(target.getParent());
            try (var in = zip.getInputStream(entry)) { Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING); }
        }
    }

    private static NativeSdk readSdk(String name, Path root, String platform, String linkage, Properties info, File archive) throws IOException {
        String location = info.getProperty("location", "");
        String implib = info.getProperty("implib", "");
        if (location.isEmpty() || (linkage.equals("shared") && platform.startsWith("windows-") && implib.isEmpty())) {
            throw new IOException("Missing link input in " + name + " " + platform + "/" + linkage + " SDK: " + archive);
        }
        for (String key : List.of("location", "implib")) {
            String value = info.getProperty(key, "");
            if (value.isEmpty()) continue;
            var target = root.resolve(value).normalize();
            if (!target.startsWith(root) || !Files.isRegularFile(target)) {
                throw new IOException("Missing " + name + " " + platform + "/" + linkage + " " + key + ": " + value);
            }
        }
        String version = info.getProperty("compilerVersion", "");
        if (!version.matches("[0-9]+(\\.[0-9]+)*") || !info.containsKey("configuration")
                || List.of("abi", "compiler", "crt").stream()
                .anyMatch(key -> info.getProperty(key, "").isEmpty())) {
            throw new IOException("Incomplete ABI or compiler metadata for " + name + " " + platform + "/" + linkage + " in " + archive);
        }
        var features = new TreeMap<String, String>();
        for (var key : info.stringPropertyNames()) {
            if (key.startsWith("feature.")) features.put(key, info.getProperty(key));
        }
        return new NativeSdk(name, root.toFile(), info.getProperty("abi"), linkage, location, implib.isEmpty() ? null : implib,
                info.getProperty("generator", ""), info.getProperty("configuration"), info.getProperty("compiler"), version,
                info.getProperty("crt"), features);
    }
}
