package com.github.xpenatan.jparser.builder;

import com.github.xpenatan.jparser.builder.tool.LibraryBackend;
import java.io.File;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Implementation sources and toolchain options for a native build. */
public class NativeBuildOptions {
    final List<File> sources = new ArrayList<>();
    final List<String> includes = new ArrayList<>();
    final List<String> excludes = new ArrayList<>();
    final List<NativeFlag> flags = new ArrayList<>();
    final Map<String, String> cmake = new LinkedHashMap<>();

    final LinkedHashSet<String> architectures = new LinkedHashSet<>();
    final EnumSet<LibraryBackend> bridges = EnumSet.noneOf(LibraryBackend.class);
    private final LinkedHashSet<String> removed = new LinkedHashSet<>();
    private boolean reset;
    final Map<String, NativeBuildOptions> byArchitecture = new LinkedHashMap<>();
    String project;

    NativeBuildOptions() {}

    static NativeBuildOptions defaults() {
        var options = new NativeBuildOptions();
        options.project = Builder.DEFAULT_CMAKE_HEADER;
        options.cmake.put("CMAKE_CXX_STANDARD", Builder.DEFAULT_CXX_STANDARD);
        return options;
    }

    /**
     * Opt in to the NDK toolchain at {@code ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake}.
     * Sets only {@code CMAKE_TOOLCHAIN_FILE}. If the variable is unset, leaves the cache unchanged
     * so other platforms can still be configured. Set {@code ANDROID_ABI} and the API level explicitly.
     */
    public void androidNdkToolchain() {
        String ndk = System.getenv("ANDROID_NDK_HOME");
        if (ndk != null && !ndk.isBlank()) {
            put("CMAKE_TOOLCHAIN_FILE", new File(ndk, "build/cmake/android.toolchain.cmake").getPath().replace('\\', '/'));
        }
    }

    /**
     * Opt in to the Emscripten CMake toolchain under {@code EMSDK/upstream/emscripten}.
     * Leaves the cache unchanged without {@code EMSDK}. The generator and WebIDL check are separate choices.
     */
    public void emscriptenToolchain() {
        String sdk = System.getenv("EMSDK");
        if (sdk != null && !sdk.isBlank()) {
            put("CMAKE_TOOLCHAIN_FILE", new File(sdk, "upstream/emscripten/cmake/Modules/Platform/Emscripten.cmake")
                    .getPath().replace('\\', '/'));
        }
    }

    /**
     * Enable the optional WebIDL check using {@code EMSDK/upstream/emscripten/tools/webidl_binder.py}
     * and the given Python executable. Leaves both {@code JP_WEBIDL_*} entries unchanged without {@code EMSDK}.
     */
    public void webIdlBinder(String python) {
        if (python.isBlank()) throw new IllegalArgumentException("Expected a Python executable");
        String sdk = System.getenv("EMSDK");
        if (sdk != null && !sdk.isBlank()) {
            put("JP_WEBIDL_BINDER", new File(sdk, "upstream/emscripten/tools/webidl_binder.py").getPath().replace('\\', '/'));
            put("JP_WEBIDL_PYTHON", python);
        }
    }

    /** Replace the complete {@link Builder#DEFAULT_CMAKE_HEADER} or call without arguments to omit it. */
    public void cmakeLists(String... lines) {
        project = String.join("\n", lines);
    }

    /** Replace the inherited list. Defaults are x86_64 on Windows/Linux and x86_64 plus aarch64 on macOS.
     * Android and iOS require explicit architectures. Calls within one scope accumulate. */
    public void architectures(String... names) {
        for (String name : names) {
            if (!name.matches("[A-Za-z0-9_]+(?:-[A-Za-z0-9_]+)*")) {
                throw new IllegalArgumentException("Invalid target architecture: " + name);
            }
            architectures.add(name);
        }
    }

    public void architecture(String name, String... arguments) {
        architectures(name);
        var options = new NativeBuildOptions();
        options.cmake(arguments);
        if (options.cmake.containsKey("BUILD_SHARED_LIBS") || options.removed.contains("BUILD_SHARED_LIBS"))
            throw new IllegalArgumentException("Set BUILD_SHARED_LIBS on the binding or platform");
        byArchitecture.put(name, options);
    }

    /** Include the listed adapters when preparing a static SDK for combined linking. */
    public void includeBridge(LibraryBackend... adapters) {
        for (var adapter : adapters) {
            if (adapter != LibraryBackend.JNI && adapter != LibraryBackend.FFM)
                throw new IllegalArgumentException("Expected a JNI or FFM bridge, got " + adapter);
            bridges.add(adapter);
        }
    }

    public void addCppSource(File directory) { sources.add(Objects.requireNonNull(directory)); }
    public void addCppSource(String directory) { addCppSource(new File(directory)); }
    public void cppInclude(String... patterns) { includes.addAll(List.of(patterns)); }
    public void cppExclude(String... patterns) { excludes.addAll(List.of(patterns)); }

    /**
     * Drop all earlier and inherited CMake arguments including the C++17 default.
     * Preserves the project header, flags, architectures and sources. Reapply required linkage.
     */
    public void clearCmake() {
        reset = true;
        cmake.clear();
        removed.clear();
    }

    private void remove(String key) {
        cmake.remove(key);
        removed.add(key);
    }

    private void put(String key, String value) {
        removed.remove(key);
        cmake.put(key, value);
    }

    /**
     * Add or replace a cache entry with {@code cmake("-DKEY=value")}, remove it with
     * {@code cmake("-U", "KEY")}, or replace the generator with {@code cmake("-G", "Ninja")}.
     * An empty value is retained. With no arguments nothing changes.
     * The only default cache entry is {@code CMAKE_CXX_STANDARD=17}.
     */
    public void cmake(String... arguments) {
        for (int i = 0; i < arguments.length; i++) {
            String argument = arguments[i];
            if (argument.equals("-U")) {
                if (++i == arguments.length || !arguments[i].matches("[A-Za-z_][A-Za-z_0-9]*"))
                    throw new IllegalArgumentException("Expected a single cache key after -U");
                remove(arguments[i]);
                continue;
            }
            if (argument.equals("-G")) {
                if (++i == arguments.length || arguments[i].isBlank())
                    throw new IllegalArgumentException("Expected a generator name after -G");
                put("CMAKE_GENERATOR", arguments[i]);
                continue;
            }
            int equals = argument.indexOf('=');
            if (equals < 3 || !argument.startsWith("-D") || !argument.substring(2, equals).matches("[A-Za-z_][A-Za-z_0-9]*")) {
                throw new IllegalArgumentException("Expected -G, -U or -DNAME=value, got " + argument);
            }
            String key = argument.substring(2, equals);
            String value = argument.substring(equals + 1);
            if (key.equals("CMAKE_BUILD_TYPE") && !value.matches("[A-Za-z][A-Za-z0-9_+-]*")) {
                throw new IllegalArgumentException("Invalid CMAKE_BUILD_TYPE: " + value);
            }
            put(key, value);
        }
    }

    public void cFlags(String... values) { addFlags(NativeFlag.Kind.C, values); }
    public void cppFlags(String... values) { addFlags(NativeFlag.Kind.CPP, values); }
    public void linkerFlags(String... values) { addFlags(NativeFlag.Kind.LINK, values); }

    private void addFlags(NativeFlag.Kind kind, String... values) {
        for (String value : List.of(values)) {
            if (value.isBlank()) throw new IllegalArgumentException("Empty native flag");
            flags.add(new NativeFlag(kind, value));
        }
    }

    java.util.Set<String> removedKeys() { return java.util.Set.copyOf(removed); }

    void append(NativeBuildOptions other) {
        sources.addAll(other.sources);
        includes.addAll(other.includes);
        excludes.addAll(other.excludes);
        flags.addAll(other.flags);
        if (other.reset) clearCmake();
        other.removed.forEach(this::remove);
        other.cmake.forEach(this::put);
        if (other.project != null) project = other.project;
        if (!other.architectures.isEmpty()) {
            architectures.clear();
            byArchitecture.clear();
            byArchitecture.putAll(other.byArchitecture);
            architectures.addAll(other.architectures);
        }
        bridges.addAll(other.bridges);
    }
}
