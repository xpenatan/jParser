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
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.zip.ZipFile;

/** Matches browser assets to the loaders in the Java binding JARs. */
final class WebAssets {
    private WebAssets() {}

    static File prepare(Collection<? extends File> bindings, Collection<? extends File> runtimes, File destination) {
        BuildFiles.protectInputs(destination, bindings);
        BuildFiles.protectInputs(destination, runtimes);
        return BuildFiles.publish(destination, stage -> {
            Path root = stage.toPath();
            var loaders = new TreeMap<String, String>();
            String prefix = LibraryArtifacts.WEB_ASSETS + "/loaders/wasm/";
            for (var jar : bindings) {
                if (!jar.isFile() || !jar.getName().endsWith(".jar")) continue;
                try (var zip = new ZipFile(jar)) {
                    for (var entry : zip.stream().filter(e -> e.getName().startsWith(prefix)).toList()) {
                        String name = entry.getName().substring(prefix.length());
                        if (!name.matches("[A-Za-z_][A-Za-z0-9_]*\\.loader\\.js")) continue;
                        String library = name.substring(0, name.indexOf('.'));
                        try (var in = zip.getInputStream(entry)) {
                            String script = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                            if (loaders.putIfAbsent(library, script) != null) throw new IOException("Duplicate web binding " + library);
                        }
                    }
                }
            }
            if (loaders.isEmpty()) throw new IOException("No jParser Wasm loaders found in the application bindings");
            for (var jar : runtimes) {
                if (!jar.isFile() || !jar.getName().endsWith(".jar")) continue;
                try (var zip = new ZipFile(jar)) {
                    for (String library : loaders.keySet()) {
                        for (String suffix : List.of(".js", ".wasm")) {
                            String name = library + suffix;
                            var entry = zip.getEntry(name);
                            if (entry == null) entry = zip.getEntry(LibraryArtifacts.WEB_ASSETS + "/" + name);
                            if (entry == null) continue;
                            try (var in = zip.getInputStream(entry)) { Files.copy(in, root.resolve(name)); }
                        }
                    }
                }
            }
            for (String library : loaders.keySet()) {
                String asset = library + ".wasm";
                if (!Files.isRegularFile(root.resolve(asset))) throw new IOException("Missing web asset " + asset);
            }
            var scripts = loaders.keySet().stream().map(name -> name + ".js").filter(file -> Files.isRegularFile(root.resolve(file))).toList();
            Files.writeString(root.resolve("jparser.js"), String.join("\n", loaders.values()) + """
                    globalThis.jpLoad = () => Promise.all(%s.map(file => new Promise((resolve, reject) => {
                        const script = document.createElement('script');
                        script.onload = resolve;
                        script.onerror = () => reject(new Error('Missing native module ' + file));
                        script.src = file;
                        document.head.appendChild(script);
                    })));
                    """.formatted(scripts.stream().map(Sources::literal).collect(Collectors.joining(",", "[", "]"))));
        });
    }
}
