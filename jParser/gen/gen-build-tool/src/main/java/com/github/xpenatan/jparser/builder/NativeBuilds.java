package com.github.xpenatan.jparser.builder;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/** Selects options for the target platform and variant before creating a CMake project. */
public final class NativeBuilds {
    private record Scope(String platform, NativeVariant variant, NativeBuildOptions options) {
        boolean matches(String target, NativeVariant build) {
            return (platform == null || target.equals(platform) || target.startsWith(platform + "-"))
                    && (variant == null || variant == build);
        }
    }

    void checkTargetScopes() {
        for (var scope : scopes) {
            if (scope.platform() == null && scope.variant() == null) continue;
            String setting = scope.platform() == null ? scope.variant().toString() : scope.platform();
            throw new IllegalArgumentException("Legacy nativeBuild setting for " + setting
                    + " conflicts with explicit targets. Move its options to the matching jni, ffm, cpp or teavm block.");
        }
    }

    private final List<Scope> scopes = new ArrayList<>();

    void include(NativeBuilds settings) { scopes.addAll(settings.scopes); }

    public void common(Consumer<NativeBuildOptions> configure) { add(null, null, configure); }

    /** Selects an OS family, an OS-architecture identifier, or web (all Emscripten variants). */
    public void platform(String platform, Consumer<NativeBuildOptions> configure) {
        add(checkedPlatform(platform), null, configure);
    }

    public void variant(NativeVariant variant, Consumer<NativeBuildOptions> configure) {
        add(null, Objects.requireNonNull(variant), configure);
    }

    public void platform(String platform, NativeVariant variant, Consumer<NativeBuildOptions> configure) {
        checkedPlatform(platform);
        if (platform.equals("web") != variant.isWeb()) {
            throw new IllegalArgumentException("Native variant " + variant + " cannot target " + platform);
        }
        add(platform, variant, configure);
    }

    private static String checkedPlatform(String platform) {
        if (!platform.matches("web|(windows|linux|macos)(-[a-z0-9_]+)?")) {
            throw new IllegalArgumentException("Unknown native build platform: " + platform);
        }
        return platform;
    }

    // The original WEB flag overload also configures linking a game from a web-static SDK.
    void legacyVariant(NativeVariant variant, Consumer<NativeBuildOptions> configure) {
        if (variant == NativeVariant.WEB) platform("web", configure);
        else add(null, variant, configure);
    }

    private void add(String platform, NativeVariant variant, Consumer<NativeBuildOptions> configure) {
        var options = new NativeBuildOptions();
        configure.accept(options);
        scopes.add(new Scope(platform, variant, options));
    }

    NativeBuildOptions resolve(String platform, NativeVariant variant) {
        var combined = new NativeBuildOptions();
        for (var scope : scopes) {
            if (scope.matches(platform, variant)) combined.append(scope.options());
        }
        return combined;
    }
}
