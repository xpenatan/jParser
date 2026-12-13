package com.github.xpenatan.jparser.loader;

import com.github.xpenatan.jparser.api.NativePlatform;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;

/** Loads native prerequisites before their dependants and optionally loads the JNI bridge. */
public final class NativeLibraryLoader {
    private static final Map<ClassLoader, NativeLibraryLoader> LOADERS = new WeakHashMap<>();
    private final Set<String> libraries = new HashSet<>();
    private final Set<String> files = new HashSet<>();
    private final Path directory;
    private Map<String, List<String>> prebuilt;

    private NativeLibraryLoader() throws IOException {
        directory = Files.createTempDirectory("jparser-");
        directory.toFile().deleteOnExit();
    }

    public static void load(Class<?> anchor, String library, boolean jni) {
        load(anchor, library, jni, System::load);
    }

    public static void load(Class<?> anchor, String library, boolean jni, Consumer<String> loadFile) {
        if (jni) loadJni(anchor, library, loadFile, System::loadLibrary);
        else loadResources(anchor, library, false, loadFile);
    }

    public static void loadJni(Class<?> anchor, String library, Consumer<String> loadFile, Consumer<String> loadByName) {
        String platform = NativePlatform.current();
        if (platform.startsWith("ios-")) return; // The JNI symbols are linked into the application.
        if (platform.startsWith("android-")) {
            try {
                String provider = new NativeLibraryResources(anchor, platform).provider(library);
                if (provider == null) {
                    loadByName.accept(library);
                } else {
                    if (!provider.matches("lib[A-Za-z0-9_+.-]+\\.so")) {
                        throw new IOException("Invalid Android provider: " + provider);
                    }
                    loadByName.accept(provider.substring(3, provider.length() - 3));
                }
            } catch (IOException ex) {
                throw new UncheckedIOException("Loading jParser library " + library, ex);
            }
            return;
        }
        loadResources(anchor, library, true, loadFile);
    }

    private static synchronized void loadResources(Class<?> anchor, String library, boolean jni, Consumer<String> loadBinary) {
        try {
            var loader = LOADERS.get(anchor.getClassLoader());
            if (loader == null) {
                loader = new NativeLibraryLoader();
                LOADERS.put(anchor.getClassLoader(), loader);
            }
            var resources = new NativeLibraryResources(anchor, NativePlatform.current());
            loader.loadLibrary(resources, library, new LinkedHashSet<>(), loadBinary);
            String legacyBridge = System.mapLibraryName(library + "_jni");
            if (jni && resources.contains(legacyBridge) && resources.provider(library) == null) {
                loader.loadFile(resources, legacyBridge, loadBinary);
            }
        } catch (IOException ex) {
            throw new UncheckedIOException("Loading jParser library " + library, ex);
        }
    }

    private void loadLibrary(NativeLibraryResources resources, String library, Set<String> visiting, Consumer<String> loadBinary) throws IOException {
        if (libraries.contains(library)) {
            return;
        }
        if (!visiting.add(library)) {
            throw new IOException("Native dependency cycle: " + visiting + " -> " + library);
        }
        for (String dependency : resources.dependencies(library)) {
            loadLibrary(resources, dependency, visiting, loadBinary);
        }
        if (prebuilt == null) prebuilt = resources.prebuiltClassifiers();
        for (String filename : prebuilt.getOrDefault(library, List.of())) {
            loadFile(resources, filename, loadBinary);
        }
        for (String filename : resources.payload(library)) {
            loadFile(resources, filename, loadBinary);
        }
        String provider = resources.provider(library);
        loadFile(resources, provider == null ? System.mapLibraryName(library) : provider, loadBinary);
        libraries.add(library);
        visiting.remove(library);
    }

    private void loadFile(NativeLibraryResources resources, String resource, Consumer<String> loadBinary) throws IOException {
        String name = resource.substring(resource.lastIndexOf('/') + 1);
        if (!files.contains(name)) {
            Path file = resources.extract(resource, directory);
            loadBinary.accept(file.toAbsolutePath().toString());
            files.add(name);
        }
    }

}
