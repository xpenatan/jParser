package com.github.xpenatan.jparser.builder;

import com.github.xpenatan.jparser.api.NativePlatform;
import com.github.xpenatan.jparser.builder.game.GameBuilder;
import com.github.xpenatan.jparser.builder.tool.LibraryBackend;
import com.github.xpenatan.jparser.model.LibraryDefinition;
import com.github.xpenatan.jparser.model.Recipe;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** Configures one library. Relative inputs resolve against its builder directory. */
public final class Builder {
    public static final String DEFAULT_CPP_PATH = "src/main/cpp";
    public static final String DEFAULT_BASE_PATH = "../base/src/main/java";
    public static final String DEFAULT_CORE_PATH = "../core/src/main/java";
    public static final String DEFAULT_API_ARTIFACT = "core";
    public static final int DEFAULT_ABI_MAJOR = 1;

    private final File directory;
    private final String name;
    private final String javaPackage;
    private final String header;
    private File output;
    private File emscriptenDirectory;
    private File bindingsRoot;
    private File source;
    private LibraryTargets.Selection targets;
    private final NativeBuilds nativeBuilds = new NativeBuilds();
    private File base;
    private File core;
    private File idl;
    private String cHeader;
    private String facade;
    private int major = DEFAULT_ABI_MAJOR;
    private String target;
    private String host = "";
    private boolean main;
    private LibraryPublication publication;
    private final Map<LibraryBackend, File> defaultAdapters;
    private final Map<LibraryBackend, File> adapterOverrides = new EnumMap<>(LibraryBackend.class);
    private final Map<String, String> symbols = new LinkedHashMap<>();
    private final Map<String, String> javaTypes = new LinkedHashMap<>();
    private final Map<String, String> methods = new LinkedHashMap<>();
    private final List<Recipe.Ref> imports = new ArrayList<>();
    private final List<Recipe.Dependency> dependencies = new ArrayList<>();
    private record BinaryKey(String platform, NativeVariant variant) {}
    private final Map<BinaryKey, Map<String, String>> binaries = new HashMap<>();
    private final Map<String, String> features = new LinkedHashMap<>();

    private Builder(File directory, String name, String javaPackage, String header) {
        this.directory = directory.toPath().toAbsolutePath().normalize().toFile();
        this.name = name;
        this.javaPackage = javaPackage;
        this.header = header;
        cHeader = header;
        output = new File(this.directory, "build");
        source = new File(this.directory, DEFAULT_CPP_PATH);
        base = new File(this.directory, DEFAULT_BASE_PATH);
        core = this.directory.toPath().resolve(DEFAULT_CORE_PATH).normalize().toFile();
        bindingsRoot = resolve(new File("../" + LibraryBackend.DEFAULT_BINDINGS_MODULE));
        defaultAdapters = LibraryBackend.sourceDirectories(this.directory);
        facade = defaultFacade(name);
        target = defaultTarget(name);
        publication = new LibraryPublication(javaPackage, DEFAULT_API_ARTIFACT, "local");
    }

    public static Builder library(File directory, String name, String javaPackage, String nativeHeader) {
        return new Builder(directory, name, javaPackage, nativeHeader);
    }

    private LibraryTargets.Selection targets() {
        if (targets == null) targets = new LibraryTargets.Selection();
        return targets;
    }

    public Builder shared(Consumer<Builder> configure) { targets(); configure.accept(this); return this; }
    public Builder jni(Consumer<LibraryTargets.Jni> configure) { configure.accept(targets().jni); return this; }
    public Builder jni(String name, Consumer<LibraryTargets.Jni> configure) {
        configure.accept(targets().named(LibraryBackend.JNI, name, new LibraryTargets.Jni()));
        return this;
    }

    public Builder ffm(Consumer<LibraryTargets.Desktop<NativeBuildOptions>> configure) { configure.accept(targets().ffm); return this; }
    public Builder ffm(String name, Consumer<LibraryTargets.Desktop<NativeBuildOptions>> configure) {
        configure.accept(targets().named(LibraryBackend.FFM, name, new LibraryTargets.Desktop<>(NativeBuildOptions::new)));
        return this;
    }

    public Builder cpp(Consumer<LibraryTargets.Cpp> configure) { configure.accept(targets().cpp); return this; }
    public Builder cpp(String name, Consumer<LibraryTargets.Cpp> configure) {
        configure.accept(targets().named(LibraryBackend.CPP, name, new LibraryTargets.Cpp()));
        return this;
    }

    /** Generate the Java browser binding and its Emscripten Wasm library. */
    public Builder web() { return web(options -> {}); }
    public Builder web(Consumer<NativeBuildOptions> configure) { targets().web.select("web", configure); return this; }

    public Builder web(String name, Consumer<NativeBuildOptions> configure) {
        targets().named(LibraryBackend.WEB, name, new LibraryTargets.Scope<>(NativeBuildOptions::new)).select("web", configure);
        return this;
    }

    public LibraryPlan plan() {
        if (targets != null) nativeBuilds.checkTargetScopes();
        return new LibraryPlan(this, output, core, adapterSources(), targets);
    }

    public static GameBuilder game(Collection<? extends File> apiClasspath) { return new GameBuilder(apiClasspath); }

    public static String hostPlatform() { return NativePlatform.current(); }
    public static String defaultFacade(String name) { return Recipe.title(name) + "s"; }
    public static String defaultTarget(String name) { return name + "_impl"; }
    public File getDirectory() { return directory; }
    public LibraryPublication getPublication() { return publication; }

    public Builder publication(String group, String apiArtifact, String version) {
        publication = new LibraryPublication(group, apiArtifact, version);
        return this;
    }

    public Builder buildDirectory(File value) {
        output = resolve(value);
        return this;
    }

    /** Sets the primary source root, whose include directory supplies the public native headers. */
    public Builder cppSource(File value) {
        source = resolve(value);
        return this;
    }

    /** Adds an implementation source directory. Relative paths resolve against the builder directory. */
    public Builder addCppSource(File directory) {
        nativeBuilds.common(options -> options.addCppSource(directory));
        return this;
    }

    /**
     * Adds case-sensitive globs relative to each source root. Any matching include selects a file.
     * Use * and ? within a path segment and ** across directories. With no includes, all candidates qualify.
     */
    public Builder cppInclude(String... patterns) {
        nativeBuilds.common(options -> options.cppInclude(patterns));
        return this;
    }

    /** Excludes matching files even when they also match an include or occur under overlapping roots. */
    public Builder cppExclude(String... patterns) {
        nativeBuilds.common(options -> options.cppExclude(patterns));
        return this;
    }

    /** Defines a C/C++ preprocessor macro on all variants. */
    public Builder define(String name, String value) {
        return define(null, name, value);
    }

    public Builder define(NativeVariant variant, String name, String value) {
        nativeBuilds.legacyVariant(variant, options -> options.define(name, value));
        return this;
    }

    /** Pass CMake cache definitions to every target. */
    public Builder cmake(String... arguments) {
        nativeBuilds.common(options -> options.cmake(arguments));
        return this;
    }

    /** Set the library-wide default for native debug information. */
    public Builder debugSymbols(boolean enabled) {
        nativeBuilds.common(options -> options.debugSymbols(enabled));
        return this;
    }

    /** Use the toolchain and user-supplied options for all symbol settings. */
    public Builder customDebugSymbols() {
        nativeBuilds.common(NativeBuildOptions::customDebugSymbols);
        return this;
    }

    /** Adds compiler arguments for C sources in all native variants, one argument per string. */
    public Builder cFlags(String... values) {
        return cFlags(null, values);
    }

    public Builder cFlags(NativeVariant variant, String... values) {
        nativeBuilds.legacyVariant(variant, options -> options.cFlags(values));
        return this;
    }

    /** Sets the common C++ language level. Individual targets can override it. */
    public Builder cppStandard(int standard) {
        nativeBuilds.common(options -> options.cppStandard(standard));
        return this;
    }

    public Builder cppFlags(String... values) {
        return cppFlags(null, values);
    }

    public Builder cppFlags(NativeVariant variant, String... values) {
        nativeBuilds.legacyVariant(variant, options -> options.cppFlags(values));
        return this;
    }

    /** Adds options to native link steps. Static archives are created by an archiver. */
    public Builder linkerFlags(String... values) {
        return linkerFlags(null, values);
    }

    public Builder linkerFlags(NativeVariant variant, String... values) {
        nativeBuilds.legacyVariant(variant, options -> options.linkerFlags(values));
        return this;
    }

    /** Configures common, platform-specific and variant-specific native build settings in declaration order. */
    public Builder nativeBuild(Consumer<NativeBuilds> configure) {
        configure.accept(nativeBuilds);
        return this;
    }

    public Builder nativeBuild(NativeBuilds settings) {
        nativeBuilds.include(settings);
        return this;
    }

    public Builder nativeCHeader(String value) {
        cHeader = value;
        return this;
    }

    public Builder baseSource(File value) {
        base = resolve(value);
        return this;
    }

    public Builder coreSource(File value) {
        core = resolve(value);
        return this;
    }

    /** Sets the parent of binding modules such as bindings/jni and bindings/cpp. */
    public Builder bindingsDirectory(File value) {
        bindingsRoot = resolve(value);
        for (var backend : LibraryBackend.values()) {
            defaultAdapters.put(backend, new File(backend.moduleUnder(bindingsRoot), "src/main/java"));
        }
        return this;
    }

    /** Sets the root directory for platform-specific adapters. */
    public Builder platformDirectory(File value) {
        File root = resolve(value);
        for (var backend : LibraryBackend.values()) defaultAdapters.put(backend, backend.sourceUnder(root));
        return this;
    }

    /** Overrides the complete Java source root for this backend, including when platformDirectory is set later. */
    public Builder adapterSource(LibraryBackend backend, File value) {
        adapterOverrides.put(backend, resolve(value));
        return this;
    }

    public Builder idlFile(File value) {
        idl = resolve(value);
        return this;
    }

    public Builder facadeName(String value) {
        facade = value;
        return this;
    }

    public Builder abiMajor(int value) {
        major = value;
        return this;
    }

    public Builder cmakeTarget(String value) {
        target = value;
        return this;
    }

    public Builder webHost(String value) {
        host = value;
        return this;
    }

    public Builder webMain(boolean value) {
        main = value;
        return this;
    }

    public Builder features(Map<String, String> values) {
        features.putAll(values);
        return this;
    }

    public Builder bindSymbol(String method, String symbol) {
        symbols.put(method, symbol);
        return this;
    }

    private boolean obfuscateBindings;

    /** Use deterministic opaque names for generated binding holders and operation symbols. */
    public Builder obfuscateBindings(boolean enabled) {
        obfuscateBindings = enabled;
        return this;
    }

    /** Sets the Java type for a transfer interface. Typed NativeObjects_&lt;element&gt; containers resolve from the IDL. */
    public Builder javaType(String interfaceName, String transferType) {
        javaTypes.put(interfaceName, transferType);
        return this;
    }

    public Builder nativeMethod(String method, String cppMethod) {
        methods.put(method, cppMethod);
        return this;
    }

    public Builder importType(String library, String cppType, String javaType) {
        imports.add(new Recipe.Ref(library, javaType, cppType));
        return this;
    }

    public File adapterSource(LibraryBackend backend) {
        return adapterOverrides.getOrDefault(backend, defaultAdapters.get(backend));
    }

    private Map<LibraryBackend, File> adapterSources() {
        var sources = new EnumMap<>(defaultAdapters);
        sources.putAll(adapterOverrides);
        return sources;
    }

    public Builder nativeDependency(String library, String api, String abi) {
        return nativeDependency(library, api, abi, "any");
    }

    public Builder nativeDependency(String library, String api, String abi, String linkage) {
        var parts = api.split(":", -1);
        if (parts.length != 3 || Arrays.stream(parts).anyMatch(String::isBlank) || !Set.of("any", "static", "shared").contains(linkage)) {
            throw new IllegalArgumentException("Invalid native dependency " + library + ": " + api + " (" + linkage + ")");
        }
        dependencies.add(new Recipe.Dependency(library, api, abi, linkage));
        return this;
    }

    /** Optional desktop engine installation containing include/, lib/ and (on Windows) bin/. */
    public Builder prebuiltSdk(File sdk, String engine) {
        if (sdk == null) return this;
        boolean windows = hostPlatform().startsWith("windows-");
        var headers = new File(sdk, "include");
        var archive = new File(sdk, "lib/" + (windows ? engine + "_static.lib" : "lib" + engine + "_static.a"));
        var runtime = new File(sdk, (windows ? "bin/" : "lib/") + System.mapLibraryName(engine + "_shared"));
        var imports = windows ? new File(sdk, "lib/" + engine + "_shared.lib") : null;
        prebuilt(hostPlatform(), NativeVariant.STATIC, archive, headers);
        return prebuilt(hostPlatform(), NativeVariant.SHARED, runtime, headers, imports);
    }

    public Builder prebuilt(String platform, NativeVariant variant, File binary, File headers) {
        return prebuilt(platform, variant, binary, headers, null);
    }

    public Builder prebuilt(String platform, NativeVariant variant, File binary, File headers, File importLibrary) {
        var entry = new LinkedHashMap<String, String>();
        entry.put("file", relative(binary));
        entry.put("include", relative(headers));
        entry.put("kind", variant.getLinkage().equals("shared") ? "shared" : "static");
        if (importLibrary != null) entry.put("importLibrary", relative(importLibrary));
        if (binaries.putIfAbsent(new BinaryKey(platform, variant), Map.copyOf(entry)) != null) {
            throw new IllegalArgumentException("Duplicate prebuilt " + platform + "/" + variant.getClassifier());
        }
        return this;
    }

    public LibraryDefinition definition() {
        if (idl != null && !idl.isFile()) throw new IllegalArgumentException("IDL file does not exist: " + idl);
        var input = idl == null ? new File(directory, DEFAULT_CPP_PATH + "/" + name + ".idl") : idl;
        return new LibraryDefinition(name, javaPackage, facade, major, header, input.isFile() ? relative(input) : null, relative(base),
                symbols, methods, imports, dependencies, host, main, cHeader, javaTypes, obfuscateBindings);
    }

    public Map<String, String> binaryFor(String platform, NativeVariant variant) {
        return binaries.getOrDefault(new BinaryKey(platform, variant), Map.of());
    }

    public File publicHeaders() {
        var local = new File(source, "include");
        String external = binaryFor("web", NativeVariant.WEB).get("include");
        if (external == null) external = binaryFor("web", NativeVariant.WEB_STATIC).get("include");
        if (external == null && !local.isDirectory()) {
            for (var variant : List.of(NativeVariant.SHARED, NativeVariant.STATIC, NativeVariant.SHARED_DEBUG, NativeVariant.STATIC_DEBUG)) {
                external = binaryFor(hostPlatform(), variant).get("include");
                if (external != null) break;
            }
        }
        return external == null ? local : resolve(new File(external));
    }

    public File generate() { return plan().generateBindings(); }

    public File generate(File destination) {
        return plan().bindings().generate(resolve(destination));
    }

    public LibraryArtifacts artifacts() { return artifacts(new File(output, "generated/jparser")); }

    public LibraryArtifacts artifacts(File generated) {
        return plan().artifacts(resolve(generated));
    }

    public NativeBuild nativeBuild(NativeVariant variant) {
        String platform = variant.isWeb() ? "web" : hostPlatform();
        if (targets != null) return hostRequest(variant).build();
        return compileRequest(null, platform, variant);
    }

    private LibraryPlan.Request hostRequest(NativeVariant variant) {
        var requests = plan().requests().stream().filter(r -> r.blockName().isEmpty() && r.variant() == variant && !r.mobile()).toList();
        if (requests.size() != 1) throw new IllegalArgumentException("No unique " + variant
                + " request. Select a target through plan().require(...)");
        return requests.get(0);
    }

    NativeBuild compileRequest(LibraryPlan.Target selection, String platform, NativeVariant variant) {
        var options = nativeBuilds.resolve(platform, variant);
        if (variant == NativeVariant.WEB_STATIC) {
            // These must match jNative's Emscripten runtime and its final link.
            options.cFlags("-pthread");
            options.cppFlags("-pthread", "-fwasm-exceptions", "-sWASM_LEGACY_EXCEPTIONS=0");
            options.linkerFlags("-pthread", "-fwasm-exceptions", "-sWASM_LEGACY_EXCEPTIONS=0");
        }
        if (targets != null) targets.options(selection, options);
        return new NativeBuild(variant, target, relative(source), binaryFor(platform, variant), features,
                options.sources.stream().map(this::relative).distinct().toList(), options.includes, options.excludes, options.flags, options.cmake, options.debugSymbols,
                platform, Set.of(LibraryBackend.values()));
    }

    /** Writes the configured CMake source directory and bindings without invoking the native toolchain. */
    public File generateCMake(NativeVariant variant) { return generateCMake(variant, List.of()); }

    public File generateCMake(NativeVariant variant, Collection<? extends File> dependencies) {
        return nativeBuild(variant).generateCMake(directory, generate(), dependencies.stream().map(this::resolve).toList(),
                new File(output, "cmake/" + variant.getDirectoryName()));
    }

    /** Parent of the WebAssembly native install. */
    public Builder emscriptenDirectory(File value) {
        emscriptenDirectory = resolve(value);
        return this;
    }

    public File nativeInstallDirectory(NativeVariant variant) {
        if (variant == NativeVariant.WEB) {
            File root = emscriptenDirectory == null ? new File(LibraryBackend.WEB.moduleUnder(bindingsRoot), "build/emscripten") : emscriptenDirectory;
            return new File(root, variant.getDirectoryName());
        }
        return new File(output, "jParser/" + variant.getDirectoryName());
    }

    /** Local CMake working files for this variant, shared by the SDK and Gradle entry points. */
    public File nativeWorkDirectory(NativeVariant variant) {
        return new File(output, "tmp/native/" + variant.getDirectoryName());
    }

    public File buildNative(NativeVariant variant) { return buildNative(variant, List.of()); }

    public File buildNative(NativeVariant variant, Collection<? extends File> dependencies) {
        return nativeBuild(variant).build(directory, generate(), dependencies.stream().map(this::resolve).toList(),
                nativeInstallDirectory(variant), nativeWorkDirectory(variant),
                new File(output, "cmake/" + variant.getDirectoryName()));
    }

    private File resolve(File file) { return directory.toPath().resolve(file.toPath()).normalize().toFile(); }

    private String relative(File file) {
        var basePath = directory.toPath();
        var path = resolve(file).toPath();
        if (basePath.getRoot().equals(path.getRoot())) path = basePath.relativize(path);
        return path.toString().replace(File.separatorChar, '/');
    }
}
