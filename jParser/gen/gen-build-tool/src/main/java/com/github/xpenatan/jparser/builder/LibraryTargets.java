package com.github.xpenatan.jparser.builder;

import com.github.xpenatan.jparser.builder.tool.LibraryBackend;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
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

    public abstract static class Scope<T extends NativeBuildOptions> {
        private final Supplier<T> options;
        final T defaults;
        final Map<String, T> targets = new LinkedHashMap<>();

        Scope(Supplier<T> options) {
            this.options = options;
            defaults = options.get();
        }

        public void shared(Consumer<T> configure) { configure.accept(defaults); }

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

    public static final class TeaVm extends Scope<NativeBuildOptions> {
        TeaVm() { super(NativeBuildOptions::new); }
        public void js() { js(t -> {}); }
        public void wasm() { wasm(t -> {}); }
        public void js(Consumer<NativeBuildOptions> configure) { select("js", configure); }
        public void wasm(Consumer<NativeBuildOptions> configure) { select("wasm", configure); }
    }

    static final class Selection {
        final Jni jni = new Jni();
        final Desktop<NativeBuildOptions> ffm = new Desktop<>(NativeBuildOptions::new);
        final Cpp cpp = new Cpp();
        final TeaVm teavm = new TeaVm();

        List<LibraryPlan.Target> resolve() {
            List<LibraryPlan.Target> result = new ArrayList<>();
            jni.targets.keySet().forEach(os -> result.add(new LibraryPlan.Target(LibraryBackend.JNI, os, SHARED)));
            ffm.targets.keySet().forEach(os -> result.add(new LibraryPlan.Target(LibraryBackend.FFM, os, SHARED)));
            cpp.targets.forEach((os, options) -> {
                var linkage = options.linkage.isEmpty() ? cpp.defaults.linkage : options.linkage;
                for (var variant : linkage.isEmpty() ? EnumSet.of(STATIC) : linkage) {
                    if (variant == SHARED && (os.equals("web") || os.equals("ios"))) {
                        throw new IllegalArgumentException("cpp." + os + " supports staticLibrary() only");
                    }
                    result.add(new LibraryPlan.Target(LibraryBackend.CPP, os, os.equals("web") ? WEB_STATIC : variant));
                }
            });
            teavm.targets.keySet().forEach(format -> result.add(new LibraryPlan.Target(LibraryBackend.WEB, format,
                    format.equals("js") ? WEB_JS : WEB)));
            return List.copyOf(result);
        }

        NativeBuildOptions options(LibraryPlan.Target target, NativeBuildOptions common) {
            Scope<?> scope = switch (target.backend()) {
                case JNI -> jni;
                case FFM -> ffm;
                case CPP -> cpp;
                case WEB -> teavm;
            };
            common.append(scope.defaults);
            common.append(scope.targets.get(target.platform()));
            return common;
        }
    }
}
