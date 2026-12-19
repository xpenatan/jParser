package com.github.xpenatan.jparser.builder;

import com.github.xpenatan.jparser.builder.tool.LibraryBackend;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static com.github.xpenatan.jparser.builder.NativeVariant.*;

/** Binding-specific configuration. Shared settings never enable a platform. */
public final class LibraryTargets {
    private LibraryTargets() {}

    public static final class LinkOptions extends NativeBuildOptions {
        private final EnumSet<NativeVariant> linkage = EnumSet.noneOf(NativeVariant.class);

        public void staticLibrary() { linkage.add(STATIC); }
        public void sharedLibrary() { linkage.add(SHARED); }
    }

    public static class Scope<T extends NativeBuildOptions> {
        private final Supplier<T> options;
        final T defaults;
        final Map<String, T> targets = new LinkedHashMap<>();

        Scope(Supplier<T> options) {
            this.options = options;
            defaults = options.get();
        }

        public void shared(Consumer<T> configure) { configure.accept(defaults); }
        public void cmake(String... arguments) { defaults.cmake(arguments); }
        public void debugSymbols(boolean enabled) { defaults.debugSymbols(enabled); }
        public void customDebugSymbols() { defaults.customDebugSymbols(); }

        final void select(String name, Consumer<T> configure) {
            configure.accept(targets.computeIfAbsent(name, key -> options.get()));
        }
    }

    public static class Desktop<T extends NativeBuildOptions> extends Scope<T> {
        Desktop(Supplier<T> options) { super(options); }

        public void windows() { windows(t -> {}); }
        public void linux() { linux(t -> {}); }
        public void macos() { macos(t -> {}); }
        public void windows(Consumer<T> configure) { select("windows", configure); }
        public void linux(Consumer<T> configure) { select("linux", configure); }
        public void macos(Consumer<T> configure) { select("macos", configure); }
    }

    public static final class Jni extends Desktop<NativeBuildOptions> {
        Jni() { super(NativeBuildOptions::new); }
        public void android() { android(t -> {}); }
        public void android(Consumer<NativeBuildOptions> configure) { select("android", configure); }
    }

    public static final class Cpp extends Desktop<LinkOptions> {
        Cpp() { super(LinkOptions::new); }
        public void android() { android(t -> {}); }
        public void ios() { ios(t -> {}); }
        public void web() { web(t -> {}); }
        public void android(Consumer<LinkOptions> configure) { select("android", configure); }
        public void ios(Consumer<LinkOptions> configure) { select("ios", configure); }
        public void web(Consumer<LinkOptions> configure) { select("web", configure); }
    }

    static String blockName(String name) {
        if (name == null || !name.trim().matches("[A-Za-z0-9]+(?:[ _-]+[A-Za-z0-9]+)*")) {
            throw new IllegalArgumentException("Invalid binding name '" + name + "'. Use letters, digits, spaces, hyphens or underscores.");
        }
        return name.trim().replaceAll("([a-z0-9])([A-Z])", "$1_$2").replaceAll("[ _-]+", "_").toLowerCase(Locale.ROOT);
    }

    static final class Selection {
        private record Block(LibraryBackend backend, String name) {}

        private final Map<Block, Scope<?>> scopes = new LinkedHashMap<>();
        final Jni jni = new Jni();
        final Desktop<NativeBuildOptions> ffm = new Desktop<>(NativeBuildOptions::new);
        final Cpp cpp = new Cpp();
        final Scope<NativeBuildOptions> web = new Scope<>(NativeBuildOptions::new);

        Selection() {
            scopes.put(new Block(LibraryBackend.JNI, ""), jni);
            scopes.put(new Block(LibraryBackend.FFM, ""), ffm);
            scopes.put(new Block(LibraryBackend.CPP, ""), cpp);
            scopes.put(new Block(LibraryBackend.WEB, ""), web);
        }

        <T extends Scope<?>> T named(LibraryBackend backend, String name, T scope) {
            var key = new Block(backend, blockName(name));
            if (scopes.putIfAbsent(key, scope) != null) {
                throw new IllegalArgumentException("Duplicate " + backend.getDirectory() + " configuration '" + key.name() + "'");
            }
            return scope;
        }

        List<LibraryPlan.Target> resolve() {
            List<LibraryPlan.Target> result = new ArrayList<>();
            scopes.forEach((block, scope) -> {
                if (scope instanceof Cpp cppScope) {
                    cppScope.targets.forEach((os, options) -> {
                        var linkage = options.linkage.isEmpty() ? cppScope.defaults.linkage : options.linkage;
                        for (var variant : linkage.isEmpty() ? EnumSet.of(STATIC) : linkage) {
                            if (variant == SHARED && (os.equals("web") || os.equals("ios"))) {
                                throw new IllegalArgumentException("cpp." + os + " supports staticLibrary() only");
                            }
                            result.add(target(block, os, os.equals("web") ? WEB_STATIC : variant));
                        }
                    });
                } else {
                    var variant = block.backend() == LibraryBackend.WEB ? WEB : SHARED;
                    scope.targets.keySet().forEach(os -> result.add(target(block, os, variant)));
                }
            });
            return result;
        }

        private static LibraryPlan.Target target(Block block, String platform, NativeVariant variant) {
            return new LibraryPlan.Target(block.backend(), platform, variant, block.name());
        }

        NativeBuildOptions options(LibraryPlan.Target target, NativeBuildOptions common) {
            var scope = scopes.get(new Block(target.backend(), target.blockName()));
            common.append(scope.defaults);
            common.append(scope.targets.get(target.platform()));
            return common;
        }
    }
}
