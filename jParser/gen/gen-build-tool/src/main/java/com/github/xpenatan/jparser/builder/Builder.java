package com.github.xpenatan.jparser.builder;

import com.github.xpenatan.jparser.idl.IDLRenaming;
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

/**
 * Configures one library. Relative inputs resolve against its builder directory.
 * <h2>Defaults</h2>
 * <ul>
 * <li>ABI major {@value #DEFAULT_ABI_MAJOR}. C++ standard {@value #DEFAULT_CXX_STANDARD}.
 * See {@link #DEFAULT_CMAKE_HEADER} for the generated CMake declarations.</li>
 * <li>Only selected platforms produce tasks. Windows and Linux default to x86_64,
 * macOS to x86_64 and aarch64. Android and iOS require architecture lists.</li>
 * <li>Generation-only tasks and primary classifiers are opt-in. Shared settings alone never select a binding.</li>
 * <li>Facade defaults to the title-cased library name plus "s". The native target defaults to
 * the library name plus "_impl". Web host is empty and web main is disabled.</li>
 * <li>No implicit linkage, build type, compiler flags, generator or toolchain.
 * Set BUILD_SHARED_LIBS explicitly for JNI, FFM and C++ packaging.</li>
 * <li>Source root {@value #DEFAULT_CPP_PATH}, IDL under that root named after the library.
 * Base and core use {@value #DEFAULT_BASE_PATH} and {@value #DEFAULT_CORE_PATH}.</li>
 * </ul>
 * Resolution order: defaults, library, shared platform, named binding, binding platform,
 * architecture. Use {@link #cmake} to add, replace or remove keys and {@link #clearCmake}
 * to start again. A shared platform never selects a target.
 */
public final class Builder {
    public static final int DEFAULT_ABI_MAJOR = 1;
    public static final String DEFAULT_CXX_STANDARD = "17";
    /** Generated before the binding targets. Replace or omit with {@link #cmakeLists}. */
    public static final String DEFAULT_CMAKE_HEADER = "cmake_minimum_required(VERSION 3.20)\nproject(jparser_binding LANGUAGES C CXX)";
    public static final String DEFAULT_CPP_PATH = "src/main/cpp";
    public static final String DEFAULT_BASE_PATH = "../base/src/main/java";
    public static final String DEFAULT_CORE_PATH = "../core/src/main/java";
    public static final String DEFAULT_API_ARTIFACT = "core";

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
        if (javaPackage == null || header == null) throw new IllegalArgumentException("jParser requires packageName and nativeHeader");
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

    /** A project defaults to its parent name, falling back to its own name for a standalone module. */
    public static Builder project(File directory, String parent, String module, String name, String javaPackage, String header) {
        return library(directory, name == null ? (parent == null ? module : parent) : name, javaPackage, header);
    }

    /** Explicit group overrides the project group, then the Java package. The API artifact defaults to core. */
    public Builder projectPublication(String projectGroup, String group, String apiArtifact, String version) {
        String fallback = projectGroup == null || projectGroup.isBlank() ? javaPackage : projectGroup;
        return publication(group == null ? fallback : group, apiArtifact == null ? DEFAULT_API_ARTIFACT : apiArtifact, version);
    }

    private LibraryTargets.Selection targets() {
        if (targets == null) targets = new LibraryTargets.Selection();
        return targets;
    }

    private final BindingPolicy policy = new BindingPolicy();
    private boolean sharing;

    public Builder shared(Consumer<Builder> configure) {
        targets();
        boolean previous = sharing;
        sharing = true;
        try { configure.accept(this); } finally { sharing = previous; }
        return this;
    }

    /** Shared FFM generation rules. No native build is selected. See {@link FfmBindingOptions}. */
    public Builder ffm(Consumer<FfmBindingOptions> configure) {
        if (!sharing) throw new IllegalArgumentException("Use shared { ffm { ... } } for generation or ffm(name) for a build");
        if (policy.ffm == null) policy.ffm = new FfmBindingOptions();
        configure.accept(policy.ffm);
        return this;
    }

    /** Receives IDL method names after explicit aliases and removal of overload suffixes. */
    public Builder idlRenaming(IDLRenaming listener) {
        policy.renaming = java.util.Objects.requireNonNull(listener);
        return this;
    }

    /** Off by default. Enable only for a separate diagnostic generation. */
    public Builder generationDebugListener(boolean enabled) { policy.trace = enabled; return this; }
    /** By default generated leaf types are final. Base classes always remain extensible. */
    public Builder finalClass(boolean value) { policy.finalClasses = value; return this; }
    public Builder finalClass(String type, boolean value) { policy.overrides.put(type, value); return this; }
    public Builder removeFinalClass(String type) { policy.overrides.remove(type); return this; }
    public Builder subPackage(String type, String path) { policy.packages.put(type, path); return this; }
    public Builder removeSubPackage(String type) { policy.packages.remove(type); return this; }
    /** Generate explicit ownership controls for this native class. Disabled by default. */
    public Builder manualOwnership(String type) { policy.ownership.add(type); return this; }
    public Builder removeManualOwnership(String type) { policy.ownership.remove(type); return this; }
    /** Transfer an independent new char[] copy. The receiver must delete[] it. Default is borrowed. */
    public Builder ownedString(String key, String parameter) { FfmBindingOptions.add(policy.owned, key, parameter); return this; }
    public Builder removeOwnedString(String key, String parameter) { FfmBindingOptions.remove(policy.owned, key, parameter); return this; }
    /** Map one unsigned 16-bit code unit. Uses the original descriptor before mapping. */
    public Builder javaChar(String key, String parameter) { FfmBindingOptions.add(policy.chars, key, parameter); return this; }
    public Builder removeJavaChar(String key, String parameter) { FfmBindingOptions.remove(policy.chars, key, parameter); return this; }
    public Builder javaCharReturn(String key) { policy.results.add(key); return this; }
    public Builder removeJavaCharReturn(String key) { policy.results.remove(key); return this; }
    /** Shared windows options. Does not select this platform. */
    public Builder windows(Consumer<NativeBuildOptions> configure) {
        targets().platform("windows", configure);
        return this;
    }

    /** Shared linux options. Does not select this platform. */
    public Builder linux(Consumer<NativeBuildOptions> configure) {
        targets().platform("linux", configure);
        return this;
    }

    /** Shared macos options. Does not select this platform. */
    public Builder macos(Consumer<NativeBuildOptions> configure) {
        targets().platform("macos", configure);
        return this;
    }

    /** Shared android options. Does not select this platform. */
    public Builder android(Consumer<NativeBuildOptions> configure) {
        targets().platform("android", configure);
        return this;
    }

    /** Shared ios options. Does not select this platform. */
    public Builder ios(Consumer<NativeBuildOptions> configure) {
        targets().platform("ios", configure);
        return this;
    }

    /** Shared web options. Does not select this platform. */
    public Builder web(Consumer<NativeBuildOptions> configure) {
        targets().platform("web", configure);
        return this;
    }

    public Builder jni(String name, Consumer<LibraryTargets.Jni> configure) {
        configure.accept(targets().named(LibraryBackend.JNI, name, new LibraryTargets.Jni()));
        return this;
    }

    public Builder ffm(String name, Consumer<LibraryTargets.Desktop<NativeBuildOptions>> configure) {
        configure.accept(targets().named(LibraryBackend.FFM, name, new LibraryTargets.Desktop<>(NativeBuildOptions::new)));
        return this;
    }

    public Builder cpp(String name, Consumer<LibraryTargets.Cpp> configure) {
        configure.accept(targets().named(LibraryBackend.CPP, name, new LibraryTargets.Cpp()));
        return this;
    }

    /** Generate the Java browser binding and its Emscripten Wasm library. */
    public Builder web(String name, Consumer<? super LibraryTargets.WebOptions> configure) {
        targets().named(LibraryBackend.WEB, name, new LibraryTargets.Scope<>(LibraryTargets.WebOptions::new)).select("web", configure);
        return this;
    }

    public LibraryPlan plan() {
        if (targets != null) nativeBuilds.checkTargetScopes();
        return new LibraryPlan(this, output, core, adapterSources(), targets);
    }

    public static GameBuilder game(Collection<? extends File> apiClasspath) { return new GameBuilder(apiClasspath); }

    /** Desktop architectures used when a selected platform has no explicit list. Mobile targets have no default. */
    public static List<String> defaultArchitectures(String platform) {
        return switch (platform) {
            case "windows", "linux" -> List.of("x86_64");
            case "macos" -> List.of("x86_64", "aarch64");
            default -> List.of();
        };
    }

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

    /** Replace the {@link #DEFAULT_CMAKE_HEADER CMake 3.20 C/C++ header}. No arguments omit it. */
    public Builder cmakeLists(String... lines) {
        nativeBuilds.common(o -> o.cmakeLists(lines));
        return this;
    }

    /** Remove inherited -D and -G arguments, including the C++17 default. Preserve the header and flags. */
    public Builder clearCmake() {
        nativeBuilds.common(NativeBuildOptions::clearCmake);
        return this;
    }

    /** Add or replace with {@code cmake("-DKEY=value")}, remove with {@code cmake("-U", "KEY")}.
     * Empty values are retained. See {@link NativeBuildOptions#cmake} for generator and cache options.
     * <pre>{@code
     * library.cmake("-DTRACE=ON");
     * library.linux(l -> l.cmake("-DTRACE=OFF"));
     * library.windows(w -> w.cmake("-U", "TRACE"));
     * }</pre>
     */
    public Builder cmake(String... arguments) {
        nativeBuilds.common(options -> options.cmake(arguments));
        return this;
    }

    /** Adds compiler arguments for C sources in all native variants, one argument per string. */
    public Builder cFlags(String... values) {
        nativeBuilds.common(options -> options.cFlags(values));
        return this;
    }

    public Builder cFlags(NativeVariant variant, String... values) {
        nativeBuilds.variant(variant, options -> options.cFlags(values));
        return this;
    }

    public Builder cppFlags(String... values) {
        nativeBuilds.common(options -> options.cppFlags(values));
        return this;
    }

    public Builder cppFlags(NativeVariant variant, String... values) {
        nativeBuilds.variant(variant, options -> options.cppFlags(values));
        return this;
    }

    /** Adds options to native link steps. Static archives are created by an archiver. */
    public Builder linkerFlags(String... values) {
        nativeBuilds.common(options -> options.linkerFlags(values));
        return this;
    }

    public Builder linkerFlags(NativeVariant variant, String... values) {
        nativeBuilds.variant(variant, options -> options.linkerFlags(values));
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

    /** Native symbol and fingerprint version. Defaults to {@value #DEFAULT_ABI_MAJOR}. */
    public Builder abiMajor(int value) {
        if (value < 1) throw new IllegalArgumentException("abiMajor must be positive");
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
        if (variant == NativeVariant.WEB) throw new IllegalArgumentException("A prebuilt input needs a static or shared SDK variant");
        entry.put("kind", variant.getLinkage());
        if (importLibrary != null) entry.put("importLibrary", relative(importLibrary));
        if (binaries.putIfAbsent(new BinaryKey(platform, variant), Map.copyOf(entry)) != null) {
            throw new IllegalArgumentException("Duplicate prebuilt " + platform + "/" + variant.getClassifier());
        }
        return this;
    }

    public LibraryDefinition definition() { return definition(true); }

    LibraryDefinition definition(boolean ffmSelected) {
        if (idl != null && !idl.isFile()) throw new IllegalArgumentException("IDL file does not exist: " + idl);
        var input = idl == null ? new File(directory, DEFAULT_CPP_PATH + "/" + name + ".idl") : idl;
        return policy.resolve(directory, new LibraryDefinition(name, javaPackage, facade, major, header, input.isFile() ? relative(input) : null, relative(base),
                symbols, methods, imports, dependencies, host, main, cHeader, javaTypes, obfuscateBindings), ffmSelected);
    }

    public Map<String, String> binaryFor(String platform, NativeVariant variant) {
        return binaries.getOrDefault(new BinaryKey(platform, variant), Map.of());
    }

    public File publicHeaders() {
        var local = new File(source, "include");
        String external = binaryFor("web", NativeVariant.WEB).get("include");
        if (external == null) external = binaryFor("web", NativeVariant.WEB_STATIC).get("include");
        if (external == null) external = binaryFor("web", NativeVariant.WEB_SHARED).get("include");
        if (external == null && !local.isDirectory()) {
            for (var variant : List.of(NativeVariant.SHARED, NativeVariant.STATIC)) {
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
        var requests = plan().requests().stream().filter(r -> r.variant() == variant && !r.mobile()).toList();
        if (requests.size() != 1) throw new IllegalArgumentException("No unique " + variant
                + " request. Select a target through plan().require(...)");
        return requests.get(0);
    }

    NativeBuild compileRequest(LibraryPlan.Target selection, String platform, NativeVariant variant) {
        var options = nativeBuilds.resolve(platform, variant);
        if (targets != null) {
            targets.options(selection, options);
            if (!variant.isWeb()) {
                var arch = platform.substring(selection.platform().length() + 1);
                var specific = options.byArchitecture.get(arch);
                if (specific != null) options.append(specific);
                options.cmake.replaceAll((key, value) -> value.replace("@ARCH@", arch));
            }
        }
        var backends = java.util.EnumSet.noneOf(LibraryBackend.class);
        if (selection != null) backends.add(selection.backend());
        if (!options.bridges.isEmpty()) {
            if (selection == null || selection.backend() != LibraryBackend.CPP || variant != NativeVariant.STATIC)
                throw new IllegalArgumentException("includeBridge requires a static C++ SDK");
            backends.addAll(options.bridges);
        }
        return new NativeBuild(variant, target, relative(source), binaryFor(platform, variant), features,
                options.sources.stream().map(this::relative).distinct().toList(), options.includes, options.excludes, options.flags, options.cmake,
                platform, backends, options.project, options.removedKeys());
    }

    /** Writes the configured CMake source directory and bindings without invoking the native toolchain. */
    public File generateCMake(NativeVariant variant) { return generateCMake(variant, List.of()); }

    public File generateCMake(NativeVariant variant, Collection<? extends File> dependencies) {
        var request = targets == null ? null : hostRequest(variant);
        var build = request == null ? nativeBuild(variant) : request.build();
        var project = request == null ? new File(output, "cmake/" + variant.getDirectoryName()) : request.project();
        return build.generateCMake(directory, generate(new File(output, "generated/jparser")),
                dependencies.stream().map(this::resolve).toList(), project);
    }

    /** Parent of the WebAssembly native install. */
    public Builder emscriptenDirectory(File value) {
        emscriptenDirectory = resolve(value);
        return this;
    }

    public File nativeInstallDirectory(NativeVariant variant) {
        return targets == null ? baseInstallDirectory(variant) : hostRequest(variant).install();
    }

    File baseInstallDirectory(NativeVariant variant) {
        if (variant == NativeVariant.WEB) {
            File root = emscriptenDirectory == null ? new File(LibraryBackend.WEB.moduleUnder(bindingsRoot), "build/emscripten") : emscriptenDirectory;
            return new File(root, variant.getDirectoryName());
        }
        return new File(output, "jParser/" + variant.getDirectoryName());
    }

    /** Local CMake working files for this variant, shared by the SDK and Gradle entry points. */
    public File nativeWorkDirectory(NativeVariant variant) {
        return targets == null ? new File(output, "tmp/native/" + variant.getDirectoryName()) : hostRequest(variant).work();
    }

    public File buildNative(NativeVariant variant) { return buildNative(variant, List.of()); }

    public File buildNative(NativeVariant variant, Collection<? extends File> dependencies) {
        if (targets != null) {
            var request = hostRequest(variant);
            return request.build().build(directory, generate(), dependencies.stream().map(this::resolve).toList(),
                    request.install(), request.work(), request.project());
        }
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
