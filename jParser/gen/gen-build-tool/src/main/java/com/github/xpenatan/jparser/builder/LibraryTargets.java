package com.github.xpenatan.jparser.builder;

import com.github.xpenatan.jparser.builder.tool.LibraryBackend;
import java.util.ArrayList;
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

    public static final class WebOptions extends NativeBuildOptions {
        private boolean generateTask;
        private boolean primary;

        /** Publish under the platform classifier, without appending the configuration name. */
        public void primaryArtifact() { primary = true; }
        public void generateTask(boolean enabled) { generateTask = enabled; }
    }

    public static class Scope<T extends NativeBuildOptions> {
        private final Supplier<T> options;
        final T defaults;
        private boolean generateTask;
        private boolean primary;

        /** Publish under the platform classifier, without appending the configuration name. */
        public void primaryArtifact() { primary = true; }

        /** Expose a companion CMake export task for each platform in this block. */
        public void generateTask(boolean enabled) { generateTask = enabled; }
        final Map<String, T> targets = new LinkedHashMap<>();

        Scope(Supplier<T> options) {
            this.options = options;
            defaults = options.get();
        }

        public void shared(Consumer<T> configure) { configure.accept(defaults); }
        public void clearCmake() { defaults.clearCmake(); }
        public void cmake(String... arguments) { defaults.cmake(arguments); }

        final void select(String name, Consumer<? super T> configure) {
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

    public static final class Cpp extends Desktop<NativeBuildOptions> {
        Cpp() { super(NativeBuildOptions::new); }
        public void android() { android(t -> {}); }
        public void ios() { ios(t -> {}); }
        public void web() { web(t -> {}); }
        public void android(Consumer<NativeBuildOptions> configure) { select("android", configure); }
        public void ios(Consumer<NativeBuildOptions> configure) { select("ios", configure); }
        public void web(Consumer<NativeBuildOptions> configure) { select("web", configure); }
    }

    static String blockName(String name) {
        if (name == null || !name.trim().matches("[A-Za-z0-9]+(?:[ _-]+[A-Za-z0-9]+)*")) {
            throw new IllegalArgumentException("Invalid binding name '" + name + "'. Use letters, digits, spaces, hyphens or underscores.");
        }
        return name.trim().replaceAll("([a-z0-9])([A-Z])", "$1_$2").replaceAll("[ _-]+", "_").toLowerCase(Locale.ROOT);
    }

    static final class Selection {
        private record Block(LibraryBackend backend, String name) {}

        private final Map<String, NativeBuildOptions> platforms = new LinkedHashMap<>();

        void platform(String os, Consumer<NativeBuildOptions> configure) {
            configure.accept(platforms.computeIfAbsent(os, ignored -> new NativeBuildOptions()));
        }

        private NativeBuildOptions merge(NativeBuildOptions common, Scope<?> scope, String os) {
            var shared = platforms.get(os);
            if (shared != null) common.append(shared);
            common.append(scope.defaults);
            common.append(scope.targets.get(os));
            return common;
        }

        private final Map<Block, Scope<?>> scopes = new LinkedHashMap<>();
        boolean primary(LibraryPlan.Target target) {
            var scope = scopes.get(new Block(target.backend(), target.blockName()));
            return scope.primary || scope.targets.get("web") instanceof WebOptions web && web.primary;
        }

        <T extends Scope<?>> T named(LibraryBackend backend, String name, T scope) {
            var key = new Block(backend, blockName(name));
            if (scopes.putIfAbsent(key, scope) != null) {
                throw new IllegalArgumentException("Duplicate " + backend.getDirectory() + " configuration '" + key.name() + "'");
            }
            return scope;
        }

        boolean generateTask(LibraryBackend backend, String name) {
            var scope = scopes.get(new Block(backend, name));
            return scope.generateTask || scope.targets.get("web") instanceof WebOptions web && web.generateTask;
        }

        List<LibraryPlan.Target> resolve() {
            List<LibraryPlan.Target> result = new ArrayList<>();
            scopes.forEach((block, scope) -> {
                scope.targets.forEach((os, options) -> {
                    if (block.backend() == LibraryBackend.WEB) {
                        result.add(target(block, os, WEB));
                        return;
                    }
                    String value = merge(new NativeBuildOptions(), scope, os).cmake.get("BUILD_SHARED_LIBS");
                    if (!"ON".equalsIgnoreCase(value) && !"OFF".equalsIgnoreCase(value)) {
                        throw new IllegalArgumentException(block.backend().getDirectory() + "(" + block.name() + ")." + os
                                + " requires -DBUILD_SHARED_LIBS=ON or -DBUILD_SHARED_LIBS=OFF for packaging");
                    }
                    boolean shared = "ON".equalsIgnoreCase(value);
                    var variant = os.equals("web") ? (shared ? WEB_SHARED : WEB_STATIC) : (shared ? SHARED : STATIC);
                    result.add(target(block, os, variant));
                });
            });
            var primaryOutputs = new java.util.HashSet<String>();
            for (var target : result) {
                var key = target.backend() + "/" + target.platform() + "/" + target.variant();
                if (primary(target) && !primaryOutputs.add(key))
                    throw new IllegalArgumentException("Multiple primary artifacts for " + key);
            }
            return result;
        }

        private static LibraryPlan.Target target(Block block, String platform, NativeVariant variant) {
            return new LibraryPlan.Target(block.backend(), platform, variant, block.name());
        }

        NativeBuildOptions options(LibraryPlan.Target target, NativeBuildOptions common) {
            var scope = scopes.get(new Block(target.backend(), target.blockName()));
            return merge(common, scope, target.platform());
        }
    }
}
