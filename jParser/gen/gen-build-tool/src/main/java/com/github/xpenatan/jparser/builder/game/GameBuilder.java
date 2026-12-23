package com.github.xpenatan.jparser.builder.game;

import com.github.xpenatan.jparser.api.NativePlatform;
import com.github.xpenatan.jparser.builder.LibraryArtifacts;
import com.github.xpenatan.jparser.builder.LibraryReference;
import com.github.xpenatan.jparser.builder.NativeVariant;
import com.github.xpenatan.jparser.builder.io.BuildFiles;
import com.github.xpenatan.jparser.builder.tool.ApiClasses;
import com.github.xpenatan.jparser.builder.tool.LibraryInputs;
import com.github.xpenatan.jparser.builder.tool.LibraryBackend;
import com.github.xpenatan.jparser.jnative.JNativeGenerator;
import com.github.xpenatan.jparser.model.Recipe;
import com.github.xpenatan.jparser.model.RecipeIO;
import java.io.File;
import java.io.InputStreamReader;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.ZipFile;

/** Resolves game metadata, generates its jNative bindings and prepares the selected SDKs. */
public final class GameBuilder {
    private final List<File> apiClasspath;

    public GameBuilder(Collection<? extends File> apiClasspath) { this.apiClasspath = List.copyOf(apiClasspath); }

    public List<LibraryReference> libraries() {
        return LibraryInputs.discover(apiClasspath).values().stream().map(LibraryReference::fromMarker).toList();
    }

    /** Stage Emscripten files and the matching web loaders for a browser application. */
    public File prepareWeb(Collection<? extends File> runtimes, File destination) {
        return WebAssets.prepare(apiClasspath, runtimes, destination, null);
    }

    /** Prepend the registrations and jpLoad to the game's existing script instead of emitting jparser.js. */
    public File prepareWeb(Collection<? extends File> runtimes, File destination, File startup) {
        return WebAssets.prepare(apiClasspath, runtimes, destination, startup);
    }

    public File generateBindings(Collection<? extends File> recipes, File destination) {
        var inputs = new ArrayList<>(apiClasspath);
        inputs.addAll(recipes);
        BuildFiles.protectInputs(destination, inputs);
        Map<String, File> origins = new TreeMap<>();
        var ordered = resolvedRecipes(recipes, origins);
        return BuildFiles.publish(destination, stage -> {
            var generator = new JNativeGenerator();
            for (var recipe : ordered) {
                if (!installCppBindings(origins.get(recipe.library()), recipe, stage.toPath())) {
                    generator.generate(recipe, stage.toPath()); // Generate imports for metadata-only recipes.
                }
                RecipeIO.write(stage.toPath().resolve("resolved/" + recipe.library() + ".json"), recipe);
            }
            JNativeGenerator.writeLibraryLoader(ordered, stage.toPath());
            // The app can register callbacks with jNative without parsing binding recipes.
            Files.writeString(stage.toPath().resolve("exports.txt"), String.join("\n", ordered.stream()
                    .filter(Recipe::usesListeners).map(Recipe::bindingType).sorted().toList()));
        });
    }

    private static boolean installCppBindings(File archive, Recipe recipe, Path destination) throws IOException {
        String prefix = LibraryArtifacts.CPP_BINDINGS + "/" + recipe.library() + "/";
        boolean java = false;
        boolean header = false;
        try (var zip = new ZipFile(archive)) {
            for (var entries = zip.entries(); entries.hasMoreElements();) {
                var entry = entries.nextElement();
                if (entry.isDirectory() || !entry.getName().startsWith(prefix)) continue;
                String name = entry.getName().substring(prefix.length());
                boolean source = name.startsWith("java/") && name.endsWith(".java");
                boolean include = name.startsWith("native/") && name.endsWith(".h");
                var file = destination.resolve(name).normalize();
                if ((!source && !include) || !file.startsWith(destination.resolve(source ? "java" : "native")) ||
                        name.contains("\\") || !destination.relativize(file).toString().replace(File.separatorChar, '/').equals(name)) {
                    throw new IOException("Invalid C++ binding entry " + entry.getName());
                }
                Files.createDirectories(file.getParent());
                try (var input = zip.getInputStream(entry)) { Files.copy(input, file); }
                java |= source;
                header |= include;
            }
            if (java && !header) {
                String name = JNativeGenerator.importHeader(recipe);
                if (name.contains("/") || name.contains("\\")) throw new IOException("Invalid C++ import header " + name);
                var entry = zip.getEntry("include/" + name);
                if (entry != null) {
                    Path folder = Files.createDirectories(destination.resolve("native"));
                    try (var input = zip.getInputStream(entry)) { Files.copy(input, folder.resolve(name)); }
                    header = true;
                }
            }
        }
        if (java != header) throw new IOException("Incomplete C++ bindings in " + archive);
        return java;
    }

    private List<Recipe> resolvedRecipes(Collection<? extends File> recipes, Map<String, File> origins) {
        var markers = LibraryInputs.discover(apiClasspath);
        var models = BuildFiles.io(() -> readRecipes(recipes, markers, origins));
        if (!models.keySet().equals(markers.keySet())) {
            var missing = new TreeSet<>(markers.keySet());
            missing.removeAll(models.keySet());
            throw new IllegalArgumentException("Missing recipes for " + missing + " in " + recipes);
        }
        var ordered = LibraryInputs.ordered(models);
        BuildFiles.io(() -> {
            var urls = new ArrayList<URL>();
            for (var file : apiClasspath) urls.add(file.toURI().toURL());
            urls.add(com.github.xpenatan.jparser.builder.LibraryArtifacts.sharedApi());
            try (var loader = new URLClassLoader(urls.toArray(URL[]::new), ClassLoader.getPlatformClassLoader())) {
                ordered.forEach(model -> ApiClasses.verify(model, loader));
            }
            return null;
        });
        return ordered;
    }

    /** Optional link templates expand @LIBRARY@ per SDK and @SYMBOL@ per exported entry point. */
    public record CombinedOptions(String cmakeLists, Map<String, String> cache,
                                  String libraryExpression, String symbolOption, boolean useDefFile) {
        public CombinedOptions {
            cache = Map.copyOf(cache);
            for (String key : cache.keySet()) {
                if (!key.matches("[a-zA-Z_][a-zA-Z0-9_]*")) throw new IllegalArgumentException("Invalid CMake key " + key);
            }
        }
    }

    /** Generates a desktop JNI or FFM final-link project from the game's published library inputs. */
    public File generateCombinedCMake(String name, LibraryBackend backend, Collection<? extends File> recipes,
                                      Collection<? extends File> staticSdks, File project, CombinedOptions options) {
        CombinedNativeBuild.requireDesktopBackend(backend);
        var inputs = new ArrayList<>(apiClasspath);
        inputs.addAll(recipes);
        inputs.addAll(staticSdks);
        BuildFiles.protectInputs(project, inputs);
        return CombinedNativeBuild.generate(name, backend, resolvedRecipes(recipes, new TreeMap<>()), staticSdks, project, options);
    }

    /** Compiles an exported combined project and writes the class-free runtime JAR. */
    public File buildCombinedNatives(File project, File work, File runtimeJar) {
        return CombinedNativeBuild.build(project, work, runtimeJar);
    }

    private static Map<String, Recipe> readRecipes(Collection<? extends File> files, Map<String, Properties> markers,
                                                   Map<String, File> origins) throws IOException {
        var models = new TreeMap<String, Recipe>();
        for (File file : files) {
            try (var zip = new ZipFile(file)) {
                for (var entries = zip.entries(); entries.hasMoreElements();) {
                    var entry = entries.nextElement();
                    String name = entry.getName();
                    if (!name.startsWith(LibraryArtifacts.RECIPES + "/") || !name.endsWith(".json")) continue;
                    try (var reader = new InputStreamReader(zip.getInputStream(entry), StandardCharsets.UTF_8)) {
                        var recipe = RecipeIO.read(reader, file + "!/" + name);
                        String id = recipe.library();
                        var marker = markers.get(id);
                        if (marker == null || !recipe.abiFingerprint().equals(marker.getProperty("abi"))) {
                            throw new IllegalArgumentException("API/recipe ABI mismatch for " + id + " in " + file);
                        }
                        if (!recipe.apiFingerprint().equals(marker.getProperty("apiFingerprint"))) {
                            throw new IllegalArgumentException("Java API signature mismatch for " + id + " in " + file);
                        }
                        if (models.putIfAbsent(id, recipe) != null) throw new IllegalArgumentException("Duplicate recipe for " + id);
                        origins.put(id, file);
                    }
                }
            }
        }
        return models;
    }

    public File prepareSdk(NativeVariant variant, Collection<? extends File> archives, File bindings, File destination) {
        return prepareSdk(variant, archives, bindings, destination, Map.of(), Map.of());
    }

    public File prepareSdk(NativeVariant variant, Collection<? extends File> archives, File bindings, File destination, Map<String, String> linkage) {
        return prepareSdk(variant, archives, bindings, destination, linkage, Map.of());
    }

    public File prepareSdk(NativeVariant variant, Collection<? extends File> archives, File bindings, File destination,
                           Map<String, String> linkage, Map<String, String> features) {
        return prepareSdk(variant.isWeb() ? "web" : NativePlatform.current(),
                variant, archives, bindings, destination, linkage, features);
    }

    /** Validate the SDK variants selected by the application. */
    public static List<NativeVariant> cppVariants(String platform, Collection<NativeVariant> requested, Map<String, String> linkage) {
        if (!platform.matches("web|(?:windows|linux|macos|android|ios)-[a-zA-Z0-9_]+(?:-[a-zA-Z0-9_]+)*"))
            throw new IllegalArgumentException("Invalid native platform " + platform);
        for (var variant : requested) {
            if (platform.equals("web") != variant.isWebSdk() || variant == NativeVariant.WEB)
                throw new IllegalArgumentException("Expected a C++ SDK for " + platform + ", got " + variant);
        }
        for (var entry : linkage.entrySet()) {
            if (!entry.getValue().equals("static") && !entry.getValue().equals("shared"))
                throw new IllegalArgumentException("Unknown native linkage for " + entry.getKey() + ": " + entry.getValue());
        }
        return List.copyOf(requested);
    }

    /** Validates the exact platform/ABI requested by the application before preparing the final link. */
    public File prepareSdk(String platform, NativeVariant variant, Collection<? extends File> archives, File bindings,
                           File destination, Map<String, String> linkage, Map<String, String> features) {
        cppVariants(platform, List.of(variant), linkage);
        var inputs = new ArrayList<>(apiClasspath);
        inputs.addAll(archives);
        inputs.add(bindings);
        BuildFiles.protectInputs(destination, inputs);
        return GameSdk.prepare(apiClasspath, platform, variant, archives, bindings, destination, linkage, features);
    }
}
