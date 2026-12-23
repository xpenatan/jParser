package com.github.xpenatan.jparser.builder;

import com.github.xpenatan.jparser.builder.tool.LibraryBackend;
import com.github.xpenatan.jparser.api.NativePlatform;
import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/** Archive layout shared by the Java SDK and its Gradle wrapper. */
public final class LibraryArtifacts {
    public static final String API_RESOURCES = "api/resources";
    public static final String RECIPES = "META-INF/jparser/recipes";
    public static final String CPP_BINDINGS = "META-INF/jparser/cpp";
    public static final String MARKERS = "META-INF/jparser/libraries";
    public static final String WEB_ASSETS = "META-INF/jparser/web";
    public static final String NATIVE_RESOURCES = "META-INF/jparser/native";

    private final String library;
    private final File generated;
    private final File publicHeaders;
    private final File coreSources;
    private final Map<LibraryBackend, File> adapterSources;
    private final LibraryPlan plan;

    public LibraryArtifacts(String library, File generated, File publicHeaders, File coreSources, Map<LibraryBackend, ? extends File> adapterSources) {
        this(library, generated, publicHeaders, coreSources, adapterSources, null);
    }

    LibraryArtifacts(String library, File generated, File publicHeaders, File coreSources, Map<LibraryBackend, ? extends File> adapterSources, LibraryPlan plan) {
        this.library = library;
        this.generated = generated;
        this.publicHeaders = publicHeaders;
        this.coreSources = coreSources;
        this.adapterSources = Map.copyOf(adapterSources);
        this.plan = plan;
    }

    /** The shared binding API lives in the SDK dependency, never in an individual library JAR. */
    public static java.net.URL sharedApi() {
        return com.github.xpenatan.jparser.api.NativeObject.class.getProtectionDomain().getCodeSource().getLocation();
    }

    private static List<File> withSharedApi(Collection<? extends File> classpath) {
        try {
            var files = new java.util.ArrayList<File>(classpath);
            files.add(new File(sharedApi().toURI()));
            return files;
        } catch (java.net.URISyntaxException error) {
            throw new IllegalStateException("Cannot resolve api-core", error);
        }
    }

    public File compileApi(File destination) { return compileApi(destination, List.of()); }

    public File compileApi(File destination, Collection<? extends File> classpath) {
        return compileApi(destination, classpath, null);
    }

    public File compileApi(File destination, Collection<? extends File> classpath, Integer release) {
        return JavaCompilation.compile(List.of(coreSources), withSharedApi(classpath), destination, release);
    }

    public File compileAdapter(LibraryBackend target, File destination, Collection<? extends File> classpath) {
        return compileAdapter(target, destination, classpath, null);
    }

    public File compileAdapter(LibraryBackend target, File destination, Collection<? extends File> classpath, Integer release) {
        return JavaCompilation.compile(List.of(adapterSources.get(target)), withSharedApi(classpath), destination, release);
    }

    private static List<ArchiveInput> classInputs(Collection<? extends File> classes) {
        var inputs = new ArrayList<ArchiveInput>();
        for (var folder : classes) inputs.add(new ArchiveInput(folder));
        return inputs;
    }

    public LibraryArchive api(Collection<? extends File> classes) {
        var inputs = classInputs(classes);
        inputs.add(new ArchiveInput(new File(generated, API_RESOURCES)));
        return new LibraryArchive(inputs);
    }

    public LibraryArchive recipe() {
        var inputs = new ArrayList<ArchiveInput>();
        inputs.add(new ArchiveInput(new File(generated, "recipe/binding.json"), RECIPES, library + ".json"));
        if (adapterSources.containsKey(LibraryBackend.CPP)) {
            String prefix = CPP_BINDINGS + "/" + library;
            inputs.add(new ArchiveInput(adapterSources.get(LibraryBackend.CPP), prefix + "/java"));
            inputs.add(new ArchiveInput(new File(generated, "cpp/native"), prefix + "/native"));
        }
        return new LibraryArchive(inputs);
    }

    public LibraryArchive sources(LibraryBackend target) {
        return new LibraryArchive(List.of(new ArchiveInput(adapterSources.get(target), "java"),
                new ArchiveInput(new File(generated, target.getDirectory())), new ArchiveInput(new File(generated, "abi"), "abi")));
    }

    public LibraryArchive headers() {
        return new LibraryArchive(List.of(new ArchiveInput(new File(generated, "abi/include"), "include"), new ArchiveInput(publicHeaders, "include")));
    }

    public LibraryArchive nativeSdk(File installed) { return new LibraryArchive(List.of(new ArchiveInput(installed))); }

    /** The host binary used with the shared JNI bindings. */
    public LibraryArchive desktopJni(File installed) {
        return nativePackage(LibraryBackend.JNI, NativeVariant.SHARED, installed);
    }

    public LibraryArchive desktopJni(Collection<? extends File> classes, File installed) {
        return desktopBindings(classes, installed);
    }

    /** Compiled FFM bindings and the native library they load, packaged in one JAR. */
    public LibraryArchive desktopFfm(Collection<? extends File> classes, File installed) {
        return desktopBindings(classes, installed);
    }

    private LibraryArchive desktopBindings(Collection<? extends File> classes, File installed) {
        var inputs = new ArrayList<>(api(classes).getInputs());
        inputs.addAll(desktopRuntime(installed).getInputs());
        return new LibraryArchive(inputs);
    }

    public LibraryArchive webResources(File installed) {
        return webResources(NativeVariant.WEB, installed);
    }

    public LibraryArchive webResources(NativeVariant variant, File installed) {
        var js = new File(installed, "lib/" + library + ".js");
        if (variant != NativeVariant.WEB) throw new IllegalArgumentException("Expected a web runtime variant, got " + variant);
        var request = webRequest(installed);
        if (request != null) return webResources(installed, !request.build().webSide());
        return webResources(installed, plan == null ? js.isFile() : plan.bindings().definition().webHost().isEmpty());
    }

    // The standalone Java SDK may pass an installation directly instead of a named target.
    private LibraryPlan.Request webRequest(File installed) {
        if (plan == null) return null;
        var builds = plan.requests().stream().filter(r -> r.variant() == NativeVariant.WEB).toList();
        if (builds.isEmpty()) return null;
        if (builds.size() == 1) return builds.get(0);
        for (var request : builds) {
            if (request.install().toPath().toAbsolutePath().normalize().equals(installed.toPath().toAbsolutePath().normalize()))
                return request;
        }
        throw new IllegalArgumentException("Ambiguous web install " + installed + ". Select a target with LibraryPlan.nativeArchive");
    }

    LibraryArchive webResources(File installed, boolean hasGlue) {
        var wasm = new ArchiveInput(new File(installed, "lib/" + library + ".wasm"));
        var js = new ArchiveInput(new File(installed, "lib/" + library + ".js"));
        return new LibraryArchive(hasGlue ? List.of(js, wasm) : List.of(wasm));
    }

    public LibraryArchive adapter(LibraryBackend target, Collection<? extends File> classes) {
        var inputs = new ArrayList<>(api(classes).getInputs());
        inputs.addAll(adapterResources(target).getInputs());
        return new LibraryArchive(inputs);
    }

    /** Backend-specific resources added alongside the compiled classes and common API resources. */
    public LibraryArchive adapterResources(LibraryBackend target) {
        var inputs = new ArrayList<ArchiveInput>();
        if (target == LibraryBackend.CPP) inputs.add(new ArchiveInput(new File(generated, "cpp/native"), "native"));
        if (target == LibraryBackend.WEB) {
            inputs.add(new ArchiveInput(new File(generated, "web/loaders"), WEB_ASSETS + "/loaders"));
            inputs.add(new ArchiveInput(new File(generated, "web/resources")));
        }
        return new LibraryArchive(inputs);
    }

    /** Native assets are published with webResources or desktopRuntime. */
    @Deprecated
    public LibraryArchive adapter(LibraryBackend target, Collection<? extends File> classes, File installed) {
        return adapter(target, classes);
    }

    /** Native runtime or C++ static link kit for the classified binding publication. */
    public LibraryArchive nativePackage(LibraryBackend backend, NativeVariant variant, File installed) {
        return nativePackage(backend, variant, installed, Builder.hostPlatform());
    }

    /** Packages a variant-specific install for the named target, including a prebuilt from another OS or ABI. */
    public LibraryArchive nativePackage(LibraryBackend backend, NativeVariant variant, File installed, String platform) {
        if (backend == LibraryBackend.WEB && variant == NativeVariant.WEB) {
            var request = webRequest(installed);
            if (request != null) return plan.nativeArchive(request, backend, installed);
        }
        return nativePackage(backend, variant, installed, platform, backend.nativeClassifier(variant, platform));
    }

    LibraryArchive nativePackage(LibraryBackend backend, NativeVariant variant, File installed, String platform, String classifier) {
        return payload(backend, variant, installed, platform).classified(library + "-" + backend.getDirectory(), classifier);
    }

    private LibraryArchive payload(LibraryBackend backend, NativeVariant variant, File installed, String platform) {
        if (backend == LibraryBackend.WEB) return webResources(variant, installed);
        if (variant.getLinkage().equals("static") || variant.isWebSdk()) return nativeSdk(installed);
        boolean windows = platform.startsWith("windows-");
        boolean apple = platform.startsWith("macos-") || platform.startsWith("ios-");
        String file = windows ? library + ".dll" : "lib" + library + (apple ? ".dylib" : ".so");
        File binary = new File(installed, (windows ? "bin/" : "lib/") + file);
        var inputs = List.of(new ArchiveInput(binary, nativeDirectory(platform)));
        return platform.startsWith("android-") ? new LibraryArchive(inputs)
                : new LibraryArchive(inputs, Map.of(NativePlatform.MANIFEST_PLATFORM, platform));
    }

    public LibraryArchive desktopRuntime(File installed) {
        return new LibraryArchive(List.of(new ArchiveInput(new File(installed, NATIVE_RESOURCES), NATIVE_RESOURCES),
                new ArchiveInput(new File(installed, "sdk.properties"), "META-INF/jparser/runtime", library + ".properties")));
    }

    /** One additional shared library imported by this binding, preloaded before the binding itself. */
    public LibraryArchive prebuiltRuntime(File binary, String platform) {
        var inputs = List.of(new ArchiveInput(binary, nativeDirectory(platform)));
        if (platform.startsWith("android-")) return new LibraryArchive(inputs);
        return new LibraryArchive(inputs, Map.of(NativePlatform.MANIFEST_PLATFORM, platform,
                NativePlatform.MANIFEST_PRELOAD_FOR, library, NativePlatform.MANIFEST_PRELOAD_FILE, binary.getName()));
    }

    private static String nativeDirectory(String platform) {
        if (!platform.matches("[a-zA-Z0-9_]+(?:-[a-zA-Z0-9_]+)+")) {
            throw new IllegalArgumentException("Expected an OS and architecture, got " + platform);
        }
        if (!platform.startsWith("android-")) return "";
        String arch = platform.substring("android-".length());
        String abi = switch (arch) {
            case "aarch64", "arm64" -> "arm64-v8a";
            case "arm", "armv7l" -> "armeabi-v7a";
            case "i386", "i686" -> "x86";
            default -> arch;
        };
        return "lib/" + abi;
    }
}
