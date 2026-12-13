package com.github.xpenatan.jparser.loader;

import com.github.xpenatan.jparser.api.NativePlatform;
import java.io.BufferedReader;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.JarURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.jar.JarFile;
import java.util.jar.Manifest;

final class NativeLibraryResources {
    private final Class<?> anchor;
    private final String platform;
    private final String nativeDirectory;

    NativeLibraryResources(Class<?> anchor, String platform) {
        this.anchor = anchor;
        this.platform = platform;
        nativeDirectory = "/META-INF/jparser/native/" + platform + "/";
    }

    List<String> dependencies(String library) throws IOException {
        var properties = new Properties();
        try (var input = open("/META-INF/jparser/libraries/" + library + ".properties")) {
            properties.load(input);
        }
        return Arrays.stream(properties.getProperty("dependencies", "").split(","))
                .filter(name -> !name.isBlank()).toList();
    }

    String provider(String library) throws IOException {
        String directory = nativeDirectory.substring(1);
        String binary = System.mapLibraryName(library);
        boolean separate = binaryResource(binary, library) != null;
        var resources = anchor.getClassLoader().getResources(directory + library + ".provider");
        if (!resources.hasMoreElements()) return null;
        var provider = resources.nextElement();
        if (resources.hasMoreElements()) throw new IOException("Conflicting native providers for " + library);
        try (var input = new BufferedReader(new InputStreamReader(provider.openStream(), StandardCharsets.UTF_8))) {
            String file = input.lines().collect(Collectors.joining("\n")).trim();
            if (separate && !binary.equals(file)) throw new IOException("Conflicting native providers for " + library);
            return file;
        }
    }

    private URL binaryResource(String name, String library) throws IOException {
        var loader = anchor.getClassLoader();
        var candidates = Collections.list(loader.getResources(nativeDirectory.substring(1) + name));
        if (!name.contains("/")) {
            for (var url : Collections.list(loader.getResources(name))) {
                String target = null;
                if (url.openConnection() instanceof JarURLConnection connection) {
                    connection.setUseCaches(false);
                    try (var jar = connection.getJarFile()) {
                        var manifest = jar.getManifest();
                        if (manifest != null) target = manifest.getMainAttributes().getValue(NativePlatform.MANIFEST_PLATFORM);
                    }
                } else if (url.getProtocol().equals("file")) {
                    var manifest = Path.of(URI.create(url.toExternalForm())).resolveSibling(JarFile.MANIFEST_NAME);
                    if (Files.isRegularFile(manifest)) {
                        try (var input = Files.newInputStream(manifest)) {
                            target = new Manifest(input).getMainAttributes().getValue(NativePlatform.MANIFEST_PLATFORM);
                        }
                    }
                }
                if (target == null || target.equals(platform)) candidates.add(url);
            }
        }
        if (candidates.size() > 1) throw new IOException("Conflicting native providers for " + library);
        return candidates.isEmpty() ? null : candidates.get(0);
    }

    boolean contains(String name) throws IOException {
        return binaryResource(name, name) != null;
    }

    Map<String, List<String>> prebuiltClassifiers() throws IOException {
        var result = new HashMap<String, List<String>>();
        var manifests = anchor.getClassLoader().getResources(JarFile.MANIFEST_NAME);
        while (manifests.hasMoreElements()) {
            var connection = manifests.nextElement().openConnection();
            connection.setUseCaches(false);
            try (var input = connection.getInputStream()) {
                var attributes = new Manifest(input).getMainAttributes();
                if (!platform.equals(attributes.getValue(NativePlatform.MANIFEST_PLATFORM))) continue;
                String library = attributes.getValue(NativePlatform.MANIFEST_PRELOAD_FOR);
                if (library == null) continue;
                String file = attributes.getValue(NativePlatform.MANIFEST_PRELOAD_FILE);
                if (file == null || !file.matches("[A-Za-z0-9_.+-]+") || file.equals(".") || file.equals("..")) {
                    throw new IOException("Invalid prebuilt native filename for " + library);
                }
                result.computeIfAbsent(library, key -> new ArrayList<>()).add(file);
            }
        }
        return result;
    }

    List<String> payload(String library) throws IOException {
        try (var input = anchor.getResourceAsStream(nativeDirectory + library + ".payload")) {
            if (input != null) {
                return new String(input.readAllBytes(), StandardCharsets.UTF_8).lines().filter(name -> !name.isBlank()).toList();
            }
        }
        String prefix = "prebuilt/" + library + "/";
        String key = nativeDirectory.substring(1) + prefix;
        var directories = anchor.getClassLoader().getResources(key);
        var files = new TreeSet<String>();
        while (directories.hasMoreElements()) {
            var url = directories.nextElement();
            if (url.openConnection() instanceof JarURLConnection connection) {
                connection.setUseCaches(false);
                try (var jar = connection.getJarFile()) {
                    jar.stream().filter(entry -> !entry.isDirectory() && entry.getName().startsWith(key))
                            .map(entry -> entry.getName().substring(key.length())).forEach(files::add);
                }
            } else if (url.getProtocol().equals("file")) {
                try (var entries = Files.list(Path.of(URI.create(url.toExternalForm())))) {
                    entries.filter(Files::isRegularFile).map(path -> path.getFileName().toString()).forEach(files::add);
                }
            } else throw new IOException("Unsupported prebuilt native resource URL: " + url);
        }
        return files.stream().map(name -> prefix + name).toList();
    }

    Path extract(String resource, Path directory) throws IOException {
        String name = resource.substring(resource.lastIndexOf('/') + 1);
        if (!resource.matches("(?:prebuilt/[A-Za-z0-9_+-]+/)?[A-Za-z0-9_.+-]+") || name.equals(".") || name.equals("..")) {
            throw new IOException("Invalid native filename " + resource);
        }
        URL url = binaryResource(resource, name);
        if (url == null) throw new FileNotFoundException("/" + resource);
        var connection = url.openConnection();
        connection.setUseCaches(false);
        try (var input = connection.getInputStream()) {
            Path file = directory.resolve(name);
            Files.copy(input, file, StandardCopyOption.REPLACE_EXISTING);
            file.toFile().deleteOnExit();
            return file;
        }
    }

    private InputStream open(String location) throws IOException {
        var input = anchor.getResourceAsStream(location);
        if (input == null) {
            throw new FileNotFoundException(location);
        }
        return input;
    }

}
