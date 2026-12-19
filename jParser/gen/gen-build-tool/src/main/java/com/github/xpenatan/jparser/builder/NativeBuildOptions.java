package com.github.xpenatan.jparser.builder;

import java.io.File;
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
    // Unset scopes inherit the enclosing policy, including an explicit opt-out.
    DebugSymbols debugSymbols;

    NativeBuildOptions() {}

    public void addCppSource(File directory) { sources.add(Objects.requireNonNull(directory)); }
    public void addCppSource(String directory) { addCppSource(new File(directory)); }
    public void cppInclude(String... patterns) { includes.addAll(List.of(patterns)); }
    public void cppExclude(String... patterns) { excludes.addAll(List.of(patterns)); }

    /** One -DNAME=value per argument. More specific scopes override earlier definitions by name. */
    public void cmake(String... arguments) {
        for (String argument : arguments) {
            int equals = argument.indexOf('=');
            if (equals < 3 || !argument.startsWith("-D") || !argument.substring(2, equals).matches("[A-Za-z_][A-Za-z_0-9]*")) {
                throw new IllegalArgumentException("Expected a CMake -DNAME=value argument, got " + argument);
            }
            String key = argument.substring(2, equals);
            String value = argument.substring(equals + 1);
            if (key.equals("CMAKE_BUILD_TYPE") && !value.matches("[A-Za-z][A-Za-z0-9_+-]*")) {
                throw new IllegalArgumentException("Invalid CMAKE_BUILD_TYPE: " + value);
            }
            cmake.put(key, value);
        }
    }

    /** Select native debug information without changing the CMake build type. */
    public void debugSymbols(boolean enabled) {
        debugSymbols = enabled ? DebugSymbols.FULL : DebugSymbols.NONE;
    }

    /** Leave all symbol decisions to the toolchain and explicit compile, link and CMake options. */
    public void customDebugSymbols() {
        debugSymbols = DebugSymbols.TOOLCHAIN;
    }

    public void define(String name, String value) {
        if (!name.matches("[A-Za-z_][A-Za-z_0-9]*")) throw new IllegalArgumentException("Invalid macro name: " + name);
        addFlags(NativeFlag.Kind.DEFINE, name + "=" + Objects.requireNonNull(value));
    }

    public void cppStandard(int standard) {
        if (standard != 17 && standard != 20 && standard != 23) throw new IllegalArgumentException("Expected C++17, 20 or 23");
        addFlags(NativeFlag.Kind.CPP_STANDARD, Integer.toString(standard));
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

    void append(NativeBuildOptions other) {
        sources.addAll(other.sources);
        includes.addAll(other.includes);
        excludes.addAll(other.excludes);
        flags.addAll(other.flags);
        cmake.putAll(other.cmake);
        if (other.debugSymbols != null) debugSymbols = other.debugSymbols;
    }
}
