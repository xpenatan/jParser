package com.github.xpenatan.jparser.builder.tool;

import com.github.xpenatan.jparser.ffm.FfmGenerator;
import com.github.xpenatan.jparser.generator.BindingGenerator;
import com.github.xpenatan.jparser.jni.JniGenerator;
import com.github.xpenatan.jparser.jnative.JNativeGenerator;
import com.github.xpenatan.jparser.web.WebGenerator;
import com.github.xpenatan.jparser.builder.NativeVariant;
import java.io.File;
import java.nio.file.Files;
import java.util.EnumMap;
import java.util.Map;

/** Backends whose generated bindings ship with the library. */
public enum LibraryBackend {
    JNI("jni", "shared/jni", "JNI", 17, new JniGenerator()),
    FFM("ffm", "desktop/ffm", "FFM", 22, new FfmGenerator()),
    WEB("web", "web/teavm", "TEAVM", 17, new WebGenerator()),
    CPP("cpp", "cpp", "JNATIVE", 17, new JNativeGenerator());

    /** The TeaVM binding retains its original Maven artifact suffix. */
    public static final LibraryBackend TEAVM = WEB;

    public static final String DEFAULT_PLATFORM_MODULE = "platform";
    public static final String DEFAULT_BINDINGS_MODULE = "bindings";
    public static final String DESKTOP_JNI_PATH = "desktop/jni";

    private final String directory;
    private final String module;
    private final String heading;
    private final int javaRelease;
    private final BindingGenerator generator;

    private LibraryBackend(String directory, String module, String heading, int javaRelease, BindingGenerator generator) {
        this.directory = directory;
        this.module = module;
        this.heading = heading;
        this.javaRelease = javaRelease;
        this.generator = generator;
    }

    public String getDirectory() {
        return directory;
    }

    public String getModule() {
        return DEFAULT_BINDINGS_MODULE + "/" + getModuleName();
    }

    /** The module name can differ from the published artifact suffix. */
    public String getModuleName() { return this == WEB ? "teavm" : directory; }

    public File moduleUnder(File bindings) {
        var preferred = new File(bindings, getModuleName());
        if (this == WEB && !preferred.isDirectory() && new File(bindings, directory).isDirectory())
            return new File(bindings, directory);
        return preferred;
    }

    /** Module path relative to the library's platform directory. */
    public String getPlatformPath() { return module; }

    /** Conventional Java source root for this backend under the supplied platform directory. */
    public File sourceUnder(File platformDirectory) {
        return platformDirectory.toPath().resolve(module).resolve("src/main/java").toFile();
    }

    /** Classifier of a native payload attached to this binding's Maven publication. */
    public String nativeClassifier(NativeVariant variant, String platform) {
        if (this == WEB) {
            if (variant == NativeVariant.WEB) return "wasm";
            if (variant == NativeVariant.WEB_JS) return "js";
        } else if (this == CPP && variant == NativeVariant.WEB_STATIC) {
            return "web-static";
        } else if (this == CPP && !variant.isWeb()) {
            return platform + "-" + variant.getClassifier();
        } else if ((this == JNI || this == FFM) && variant == NativeVariant.SHARED) {
            return platform;
        }
        throw new IllegalArgumentException("Unsupported native package " + this + "/" + variant);
    }

    public String getHeading() {
        return heading;
    }

    public int getJavaRelease() {
        return javaRelease;
    }

    public BindingGenerator getGenerator() {
        return generator;
    }

    public static Map<LibraryBackend, File> sourceDirectories(File builder) {
        var roots = new EnumMap<LibraryBackend, File>(LibraryBackend.class);
        var library = builder.toPath().toAbsolutePath().resolve("..").normalize();
        var platform = library.resolve(DEFAULT_PLATFORM_MODULE);
        var bindings = library.resolve(DEFAULT_BINDINGS_MODULE);
        // CPP also exists when an older project is built with the current SDK.
        boolean hasBindingModules = Files.isDirectory(bindings.resolve(JNI.directory))
                || Files.isDirectory(bindings.resolve(FFM.directory)) || Files.isDirectory(bindings.resolve(WEB.directory))
                || Files.isDirectory(bindings.resolve("teavm"));
        // An empty desktop/ffm module is a native package in the default layout.
        boolean legacyPlatform = Files.isDirectory(platform.resolve(JNI.module)) || Files.isDirectory(platform.resolve(WEB.module))
                || Files.isDirectory(platform.resolve(FFM.module).resolve("src/main/java"));
        for (var backend : values()) {
            var module = backend.moduleUnder(bindings.toFile()).toPath();
            if (!hasBindingModules && backend != CPP) {
                if (legacyPlatform && Files.isDirectory(platform.resolve(backend.module))) module = platform.resolve(backend.module);
                else if (Files.isDirectory(library.resolve(backend.module))) module = library.resolve(backend.module);
            }
            roots.put(backend, module.resolve("src/main/java").toFile());
        }
        return roots;
    }
}
