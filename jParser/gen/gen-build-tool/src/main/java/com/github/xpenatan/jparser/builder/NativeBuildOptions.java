package com.github.xpenatan.jparser.builder;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Implementation sources and toolchain options for a native build. */
public class NativeBuildOptions {
    final List<File> sources = new ArrayList<>();
    final List<String> includes = new ArrayList<>();
    final List<String> excludes = new ArrayList<>();
    final List<NativeFlag> flags = new ArrayList<>();

    NativeBuildOptions() {}

    public void addCppSource(File directory) { sources.add(Objects.requireNonNull(directory)); }
    public void addCppSource(String directory) { addCppSource(new File(directory)); }
    public void cppInclude(String... patterns) { includes.addAll(List.of(patterns)); }
    public void cppExclude(String... patterns) { excludes.addAll(List.of(patterns)); }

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
    }
}
