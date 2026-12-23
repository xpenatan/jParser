package com.github.xpenatan.jparser.builder.game;

import com.github.xpenatan.jparser.builder.LibraryArtifacts;
import com.github.xpenatan.jparser.builder.io.BuildFiles;
import com.github.xpenatan.jparser.generator.Sources;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Properties;
import java.util.jar.JarFile;
import java.util.TreeSet;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.zip.ZipFile;

/** Matches browser assets to the loaders in the Java binding JARs. */
final class WebAssets {
    private WebAssets() {}

    static File prepare(Collection<? extends File> bindings, Collection<? extends File> runtimes, File destination, File startup) {
        BuildFiles.protectInputs(destination, bindings);
        BuildFiles.protectInputs(destination, runtimes);
        if (startup != null) BuildFiles.protectInputs(destination, List.of(startup));
        return BuildFiles.publish(destination, stage -> {
            Path root = stage.toPath();
            var loaders = new TreeMap<String, String>();
            var definitions = new TreeMap<String, Properties>();
            String prefix = LibraryArtifacts.WEB_ASSETS + "/loaders/wasm/";
            for (var jar : bindings) {
                if (!jar.isFile() || !jar.getName().endsWith(".jar")) continue;
                try (var zip = new ZipFile(jar)) {
                    for (var entry : zip.stream().filter(e -> e.getName().startsWith(prefix)).toList()) {
                        String name = entry.getName().substring(prefix.length());
                        if (!name.matches("[A-Za-z_][A-Za-z0-9_]*\\.loader\\.js")) continue;
                        String library = name.substring(0, name.indexOf('.'));
                        var definition = new Properties();
                        var marker = zip.getEntry(LibraryArtifacts.MARKERS + "/" + library + ".properties");
                        if (marker != null) {
                            try (var in = zip.getInputStream(marker)) { definition.load(in); }
                        }
                        definitions.put(library, definition);
                        try (var in = zip.getInputStream(entry)) {
                            String script = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                            if (loaders.putIfAbsent(library, script) != null) throw new IOException("Duplicate web binding " + library);
                        }
                    }
                }
            }
            if (loaders.isEmpty()) throw new IOException("No jParser Wasm loaders found in the application bindings");
            var providers = new TreeMap<String, File>();
            var sides = new TreeSet<String>();
            String host = null;
            for (var jar : runtimes) {
                if (!jar.isFile() || !jar.getName().endsWith(".jar")) continue;
                try (var zip = new JarFile(jar)) {
                    var manifest = zip.getManifest();
                    var attributes = manifest == null ? new java.util.jar.Attributes() : manifest.getMainAttributes();
                    String classifier = attributes.getValue("JParser-Classifier");
                    for (String library : loaders.keySet()) {
                        String prefixInJar = zip.getEntry(library + ".wasm") == null ? LibraryArtifacts.WEB_ASSETS + "/" : "";
                        var entry = zip.getEntry(prefixInJar + library + ".wasm");
                        if (entry == null) continue;
                        var definition = definitions.get(library);
                        String provider = attributes.getValue("JParser-Web-Provider");
                        String expected = definition.getProperty("group") + ":" + library + "-web:" + definition.getProperty("version");
                        if (provider != null && definition.containsKey("version") && !provider.equals(expected))
                            throw new IOException("Expected " + expected + " but found " + provider + " in " + jar);
                        var previous = providers.putIfAbsent(library, jar);
                        if (previous != null) throw new IOException("Multiple Wasm providers for " + library + ": " + previous + " and " + jar);
                        Path wasm = root.resolve(library + ".wasm");
                        try (var in = zip.getInputStream(entry)) { Files.copy(in, wasm); }
                        boolean dynamic = WebAssemblyRuntime.dynamic(wasm);
                        boolean main = Boolean.parseBoolean(attributes.getValue("JParser-Web-Main"))
                                || Boolean.parseBoolean(definition.getProperty("webMain"));
                        if (classifier != null && (classifier.contains(":wasm-standalone") && dynamic
                                || classifier.contains(":wasm-shared") && !dynamic))
                            throw new IOException("Classifier conflicts with dylink.0 for " + classifier + " in " + jar);
                        var js = zip.getEntry(prefixInJar + library + ".js");
                        if (main) {
                            if (!dynamic) throw new IOException("Missing dylink.0 for main " + library);
                            if (host != null) throw new IOException("Conflicting Wasm hosts " + host + " and " + library);
                            host = library;
                        }
                        if (dynamic && !main) {
                            if (js != null) throw new IOException("Unexpected factory for side module " + library);
                            sides.add(library);
                        } else {
                            if (js == null) throw new IOException("Missing factory " + library + ".js in " + jar);
                            try (var in = zip.getInputStream(js)) { Files.copy(in, root.resolve(library + ".js")); }
                        }
                    }
                }
            }
            var placement = new StringBuilder();
            for (String library : loaders.keySet()) {
                if (!providers.containsKey(library)) throw new IOException("Missing web asset " + library + ".wasm");
                String required = definitions.get(library).getProperty("webHost", "");
                if (!required.isEmpty() && (!sides.contains(library) || !required.equals(host)))
                    throw new IOException(library + " requires Wasm host " + required);
                if (!sides.contains(library)) continue;
                if (host == null) throw new IOException("Missing Wasm host for " + library);
                placement.append("globalThis.jpDefinitions[").append(Sources.literal(library))
                        .append("].host = ").append(Sources.literal(host)).append(";\n");
            }
            var scripts = loaders.keySet().stream().map(name -> name + ".js").filter(file -> Files.isRegularFile(root.resolve(file))).toList();
            String bootstrap = loaderScript("module-loader.js.in") + "\n" + String.join("\n", loaders.values()) + "\n" + placement + """
                    let jpLoading;
                    globalThis.jpLoad = (base = "") => jpLoading ??= Promise.all(%s.map(file => new Promise((resolve, reject) => {
                        const script = document.createElement('script');
                        script.onload = resolve;
                        script.onerror = () => reject(new Error('Missing native module ' + file));
                        script.src = base + file;
                        document.head.appendChild(script);
                    }))).catch(error => { jpLoading = null; throw error; });
                    """.formatted(scripts.stream().map(Sources::literal).collect(Collectors.joining(",", "[", "]")));
            if (host != null) bootstrap += loaderScript("wasm-gc.js.in");
            if (startup == null) Files.writeString(root.resolve("jparser.js"), bootstrap);
            else Files.writeString(root.resolve(startup.getName()), bootstrap + "\n" + Files.readString(startup.toPath()));
        });
    }

    private static String loaderScript(String name) throws IOException {
        String path = "/com/github/xpenatan/jparser/loader/web/" + name;
        try (var input = WebAssets.class.getResourceAsStream(path)) {
            if (input == null) throw new IOException("Missing web launcher " + path);
            return new String(input.readAllBytes(), StandardCharsets.UTF_8)
                    .replace("\r\n", "\n");
        }
    }
}
