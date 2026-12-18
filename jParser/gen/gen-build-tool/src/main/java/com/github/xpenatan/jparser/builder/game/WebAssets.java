package com.github.xpenatan.jparser.builder.game;

import com.github.xpenatan.jparser.builder.LibraryArtifacts;
import com.github.xpenatan.jparser.builder.cmake.EmscriptenToolchain;
import com.github.xpenatan.jparser.builder.io.BuildFiles;
import com.github.xpenatan.jparser.builder.io.BuildProcess;
import com.github.xpenatan.jparser.builder.sdk.NativeSdk;
import com.github.xpenatan.jparser.builder.sdk.NativeSdkArchives;
import com.github.xpenatan.jparser.model.Recipe;
import com.github.xpenatan.jparser.model.RecipeIO;
import com.github.xpenatan.jparser.generator.Sources;
import java.util.stream.Collectors;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipFile;

/** Matches browser assets to the loaders in the Java binding JARs. */
final class WebAssets {
    private WebAssets() {}

    static File prepare(String format, Collection<? extends File> bindings, Collection<? extends File> runtimes,
                        Collection<? extends File> sharedJsSdks, File destination) {
        if (!List.of("js", "wasm").contains(format)) throw new IllegalArgumentException("Expected js or wasm, got " + format);
        if (!format.equals("js") && !sharedJsSdks.isEmpty()) throw new IllegalArgumentException("Wasm uses side modules");
        for (var inputs : List.of(bindings, runtimes, sharedJsSdks)) BuildFiles.protectInputs(destination, inputs);
        return BuildFiles.publish(destination, stage -> {
            Path root = stage.toPath();
            var loaders = new TreeMap<String, String>();
            String prefix = LibraryArtifacts.WEB_ASSETS + "/loaders/" + format + "/";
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
            if (loaders.isEmpty()) throw new IOException("No jParser " + format + " loaders found in the application bindings");
            for (var jar : runtimes) {
                if (!jar.isFile() || !jar.getName().endsWith(".jar")) continue;
                try (var zip = new ZipFile(jar)) {
                    for (String library : loaders.keySet()) {
                        for (String suffix : format.equals("js") ? List.of(".js") : List.of(".js", ".wasm")) {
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
                String asset = library + "." + format;
                if (!Files.isRegularFile(root.resolve(asset))) throw new IOException("Missing web asset " + asset);
            }
            if (!sharedJsSdks.isEmpty()) BuildFiles.temporary(work -> {
                var sdks = NativeSdkArchives.unpack(sharedJsSdks, work, "static", Map.of(), "web");
                linkSharedMemory(root, sdks);
                return null;
            });
            var scripts = loaders.keySet().stream().map(name -> name + ".js").filter(file -> Files.isRegularFile(root.resolve(file))).toList();
            Files.writeString(root.resolve("jparser.js"), String.join("\n", loaders.values()) + """
                    globalThis.jpFormat = "%s";
                    globalThis.jpLoad = () => Promise.all(%s.map(file => new Promise((resolve, reject) => {
                        const script = document.createElement('script');
                        script.onload = resolve;
                        script.onerror = () => reject(new Error('Missing native module ' + file));
                        script.src = file;
                        document.head.appendChild(script);
                    })));
                    """.formatted(format, scripts.stream().map(Sources::literal).collect(Collectors.joining(",", "[", "]"))));
        });
    }

    // wasm2js has no dynamic loader. A host and its extensions must use a single heap.
    private static void linkSharedMemory(Path root, List<NativeSdk> sdks) throws IOException {
        NativeSdk.validateToolchains(sdks, Map.of());
        var groups = new TreeMap<String, List<NativeSdk>>();
        var recipes = new TreeMap<String, Recipe>();
        for (var sdk : sdks) {
            Recipe model = RecipeIO.read(sdk.root().toPath().resolve("web/binding.json"));
            if (!model.library().equals(sdk.name()) || !model.abiFingerprint().equals(sdk.abi())) {
                throw new IOException("JS archive ABI mismatch for " + sdk.name());
            }
            String host = model.webMain() ? model.library() : model.webHost();
            groups.computeIfAbsent(host, ignored -> new ArrayList<>()).add(sdk);
            recipes.put(sdk.name(), model);
        }
        for (var group : groups.entrySet()) {
            String host = group.getKey();
            if (!recipes.containsKey(host) || !recipes.get(host).webMain()) throw new IOException("Missing web host " + host);
            if (group.getValue().size() == 1) continue;
            var environment = EmscriptenToolchain.environmentForBuild();
            var tools = Path.of(System.getenv("EMSDK"), "upstream", "emscripten");
            var compiler = tools.resolve(File.separatorChar == '\\' ? "em++.exe" : "em++");
            var flags = new LinkedHashSet<String>();
            var exports = new LinkedHashSet<String>();
            var args = new ArrayList<>(List.of(compiler.toString(), "-O2", "-fexceptions", "--no-entry",
                    "-sWASM=0", "-sSINGLE_FILE=1", "-sMODULARIZE=1", "-sEXPORT_NAME=jp_" + host,
                    "-sALLOW_MEMORY_GROWTH=1", "-sALLOW_TABLE_GROWTH=1",
                    "-sEXPORTED_RUNTIME_METHODS=HEAP8,UTF8ToString,addFunction,removeFunction,getTempRet0"));
            for (var sdk : group.getValue()) {
                var base = sdk.root().toPath();
                exports.addAll(EmscriptenToolchain.exports(recipes.get(sdk.name())));
                flags.addAll(Files.readAllLines(base.resolve("link-options.txt")));
                args.add(base.resolve(sdk.location()).toString());
                if (Files.isDirectory(base.resolve("implementation"))) {
                    try (var files = Files.list(base.resolve("implementation"))) {
                        files.sorted().map(Path::toString).forEach(args::add);
                    }
                }
                if (!host.equals(sdk.name())) Files.delete(root.resolve(sdk.name() + ".js"));
            }
            args.addAll(flags);
            args.add("-sEXPORTED_FUNCTIONS=" + String.join(",", exports));
            args.addAll(List.of("-o", root.resolve(host + ".js").toString()));
            BuildProcess.run(args, environment);
        }
    }
}
