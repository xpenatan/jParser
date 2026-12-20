package com.github.xpenatan.jparser.builder;

import com.github.xpenatan.jparser.builder.tool.LibraryBackend;
import java.io.File;
import java.util.EnumMap;
import java.util.function.Function;

/**
 * Maps a library's available modules to Builder inputs. The lookup accepts slash-separated
 * paths relative to the library and returns null for missing modules. Source roots default
 * to base, core and bindings/{jni,ffm,cpp,web} under each module's src/main/java.
 */
public final class LibraryLayout {
    public record Module(File directory, File buildDirectory) {
        File javaRoot() { return new File(directory, "src/main/java"); }
    }

    private final Function<String, Module> lookup;
    private final EnumMap<LibraryBackend, String> overrides = new EnumMap<>(LibraryBackend.class);
    private String bindings = LibraryBackend.DEFAULT_BINDINGS_MODULE;
    private String platform = LibraryBackend.DEFAULT_PLATFORM_MODULE;
    private String prefix;
    private String core = "core";

    public LibraryLayout(Function<String, Module> lookup) { this.lookup = lookup; }

    public void core(String path) { core = path; }
    public String core() { return core; }
    public void bindings(String path) { bindings = path; }
    public void platform(String path) { platform = path.replace(':', '/').replaceAll("/+$", ""); }
    public void prefix(String name) { prefix = name; }
    public void adapter(LibraryBackend backend, String path) { overrides.put(backend, path); }

    public String adapter(LibraryBackend backend) {
        if (overrides.containsKey(backend)) return overrides.get(backend);
        String preferred = bindings + "/" + backend.getModuleName();
        if (backend == LibraryBackend.CPP || lookup.apply(preferred) != null) return preferred;
        if (backend == LibraryBackend.WEB && lookup.apply(bindings + "/teavm") != null) return bindings + "/teavm";
        if (lookup.apply(bindings) != null) return preferred;

        String path = backend.getPlatformPath();
        String suffix = backend == LibraryBackend.FFM ? "desktop-ffm" : path.substring(path.indexOf('/') + 1);
        String[] roots = platform.equals(LibraryBackend.DEFAULT_PLATFORM_MODULE)
                ? new String[]{platform + "/", ""} : new String[]{platform.isEmpty() ? "" : platform + "/"};
        for (String root : roots) {
            if (lookup.apply(root + path) != null) return root + path;
            if (prefix != null) {
                String named = root + path.substring(0, path.indexOf('/') + 1) + prefix + "-" + suffix;
                if (lookup.apply(named) != null) return named;
            }
        }
        return preferred;
    }

    /** Use separate adapter roots inside the builder when no binding module is registered. */
    public void applyTo(Builder library, Module builder) {
        library.buildDirectory(builder.buildDirectory());
        var base = lookup.apply("base");
        if (base != null) library.baseSource(base.javaRoot());
        var api = lookup.apply(core);
        library.coreSource((api == null ? builder : api).javaRoot());
        for (var backend : LibraryBackend.values()) {
            var module = lookup.apply(adapter(backend));
            if (module != null) {
                library.adapterSource(backend, module.javaRoot());
            } else if (backend == LibraryBackend.WEB || backend == LibraryBackend.CPP) {
                library.adapterSource(backend, new File(builder.buildDirectory(), "generated/" + backend.getDirectory() + "/java"));
            } else {
                library.adapterSource(backend, new File(builder.directory(), "src/" + backend.getDirectory() + "/java"));
            }
            if (backend == LibraryBackend.WEB) {
                library.emscriptenDirectory(new File((module == null ? builder : module).buildDirectory(), "emscripten"));
            }
        }
    }
}
