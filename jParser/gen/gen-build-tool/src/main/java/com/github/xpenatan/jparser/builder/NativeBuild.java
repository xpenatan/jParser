package com.github.xpenatan.jparser.builder;

import com.github.xpenatan.jparser.builder.cmake.CMakeImports;
import com.github.xpenatan.jparser.builder.cmake.MobileToolchain;
import com.github.xpenatan.jparser.builder.cmake.CMakeProject;
import com.github.xpenatan.jparser.builder.cmake.CMakeSourceSelection;
import com.github.xpenatan.jparser.builder.cmake.EmscriptenToolchain;
import com.github.xpenatan.jparser.builder.cmake.PrebuiltLibrary;
import com.github.xpenatan.jparser.builder.io.BuildFiles;
import com.github.xpenatan.jparser.builder.io.BuildProcess;
import com.github.xpenatan.jparser.builder.sdk.NativeSdkArchives;
import com.github.xpenatan.jparser.builder.sdk.NativeSdkPackage;
import com.github.xpenatan.jparser.model.Recipe;
import com.github.xpenatan.jparser.model.RecipeIO;
import com.github.xpenatan.jparser.builder.tool.LibraryBackend;
import java.util.Set;
import java.io.File;
import java.io.IOException;
import java.io.Serializable;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/** Native inputs and build steps for one library variant. */
public final class NativeBuild implements Serializable {
    private final NativeVariant variant;
    private final String platform;
    private final Set<LibraryBackend> backends;
    private final String cmakeTarget;
    private final String sourcePath;
    private final List<String> additionalSources;
    private final List<String> includes;
    private final List<String> excludes;
    private final List<NativeFlag> flags;
    private final Map<String, String> cmake;
    private final DebugSymbols debugSymbols;
    private final Map<String, String> prebuilt;
    private final Map<String, String> features;

    public NativeBuild(NativeVariant variant, String cmakeTarget, String sourcePath, Map<String, String> prebuilt, Map<String, String> features) {
        this(variant, cmakeTarget, sourcePath, prebuilt, features, List.of(), List.of(), List.of(), List.of(), Map.of(), null,
                variant.isWeb() ? "web" : Builder.hostPlatform(), Set.of(LibraryBackend.values()));
    }

    NativeBuild(NativeVariant variant, String cmakeTarget, String sourcePath, Map<String, String> prebuilt,
                Map<String, String> features, List<String> additionalSources, List<String> includes, List<String> excludes, List<NativeFlag> flags,
                Map<String, String> cmake, DebugSymbols debugSymbols, String platform, Set<LibraryBackend> backends) {
        this.platform = platform;
        this.backends = Set.copyOf(backends);
        this.variant = variant;
        this.cmakeTarget = cmakeTarget;
        this.sourcePath = sourcePath;
        this.additionalSources = List.copyOf(additionalSources);
        this.flags = List.copyOf(flags);
        this.cmake = Collections.unmodifiableMap(new LinkedHashMap<>(cmake));
        this.debugSymbols = debugSymbols != null ? debugSymbols : DebugSymbols.TOOLCHAIN;
        this.includes = List.copyOf(includes);
        this.excludes = List.copyOf(excludes);
        this.prebuilt = Map.copyOf(prebuilt);
        this.features = Collections.unmodifiableMap(new LinkedHashMap<>(features));
    }

    NativeBuild withBackends(Set<LibraryBackend> selected) {
        return new NativeBuild(variant, cmakeTarget, sourcePath, prebuilt, features, additionalSources, includes, excludes, flags, cmake, debugSymbols, platform, selected);
    }

    boolean sameInputs(NativeBuild other) {
        return variant == other.variant && debugSymbols == other.debugSymbols && platform.equals(other.platform) && cmakeTarget.equals(other.cmakeTarget)
                && prebuilt.equals(other.prebuilt) && sourcePath.equals(other.sourcePath) && features.equals(other.features)
                && additionalSources.equals(other.additionalSources) && includes.equals(other.includes)
                && excludes.equals(other.excludes) && flags.equals(other.flags) && cmake.equals(other.cmake);
    }

    String describe() {
        return platform + " " + variant + " debugSymbols=" + debugSymbols + " bridges=" + backends.stream().sorted().toList()
                + " target=" + cmakeTarget + " source=" + sourcePath + " additional=" + additionalSources
                + " include=" + includes + " exclude=" + excludes + " flags=" + flags.stream().map(flag -> flag.kind() + "=" + flag.value()).toList()
                + (cmake.isEmpty() ? "" : " cmake=" + new TreeMap<>(cmake))
                + " features=" + new TreeMap<>(features) + " prebuilt=" + new TreeMap<>(prebuilt);
    }

    public String getPlatform() { return platform; }
    public Set<LibraryBackend> getBackends() { return backends; }
    public NativeVariant getVariant() { return variant; }
    /** Requested CMake configuration. An empty string leaves it up to CMake. */
    public String getConfiguration() { return cmake.getOrDefault("CMAKE_BUILD_TYPE", variant.getConfiguration()); }
    public DebugSymbols getDebugSymbols() { return debugSymbols; }
    public Map<String, String> getCmakeDefinitions() { return cmake; }
    public String getCmakeTarget() { return cmakeTarget; }
    public String getSourcePath() { return sourcePath; }
    public Map<String, String> getPrebuilt() { return prebuilt; }
    public Map<String, String> getFeatures() { return features; }

    public File sourceDirectory(File directory) {
        var source = directory.toPath().resolve(sourcePath).toFile();
        return prebuilt.isEmpty() && source.isDirectory() ? source : null;
    }

    public List<File> sourceDirectories(File directory) {
        if (!prebuilt.isEmpty()) return List.of();
        var roots = new ArrayList<File>();
        roots.add(directory.toPath().resolve(sourcePath).normalize().toFile());
        for (String path : additionalSources) roots.add(directory.toPath().resolve(path).normalize().toFile());
        return roots.stream().distinct().toList();
    }

    public List<File> prebuiltFiles(File directory) {
        return List.of("file", "include", "importLibrary").stream().filter(prebuilt::containsKey)
                .map(key -> directory.toPath().resolve(prebuilt.get(key)).toFile()).toList();
    }

    private List<File> inputs(File directory, File generated, Collection<? extends File> dependencies) {
        var inputs = new ArrayList<>(List.of(directory, generated));
        inputs.addAll(sourceDirectories(directory));
        inputs.addAll(prebuiltFiles(directory));
        inputs.addAll(dependencies);
        return inputs;
    }

    /** Generates an independently configurable CMake project. No native tools run at this stage. */
    public File generateCMake(File directory, File generated, Collection<? extends File> dependencies, File destination) {
        BuildFiles.protectInputs(destination, inputs(directory, generated, dependencies));
        return BuildFiles.exclusive(projectLock(destination), () -> writeProject(directory, generated, dependencies, destination));
    }

    private static File projectLock(File project) {
        return new File(project.getAbsoluteFile().getParentFile(), "." + project.getName() + ".cmake.lock");
    }

    private File writeProject(File directory, File generated, Collection<? extends File> dependencies, File destination) {
        return BuildFiles.publish(destination, true, stage -> {
            var model = RecipeIO.read(generated.toPath().resolve("recipe/binding.json"));
            var settings = new LinkedHashMap<String, String>();
            File project = sourceDirectory(directory);
            if (!prebuilt.isEmpty()) {
                PrebuiltLibrary.writeProject(prebuilt, model.library(), variant.getLinkage(), getConfiguration(),
                        directory, new File(stage, "imported"), cmakeTarget);
                project = new File(destination, "imported");
            }
            if (project == null) throw new IllegalArgumentException("No source project or prebuilt " + model.library() + " SDK for " + variant);
            var standard = flags.stream().filter(f -> f.kind() == NativeFlag.Kind.CPP_STANDARD)
                    .mapToInt(f -> Integer.parseInt(f.value())).reduce((old, value) -> value);
            if (standard.isPresent() && standard.getAsInt() < 20) {
                for (var op : model.operations()) {
                    if (op.member() != null && op.member().kind() == Recipe.MemberKind.OPERATOR && op.member().name().equals("<=>")) {
                        throw new IllegalArgumentException(op.source() + ":" + op.line() + ": operator <=> requires C++20. Set cppStandard(20).");
                    }
                }
            }
            standard.ifPresent(value -> {
                settings.put("CMAKE_CXX_STANDARD", Integer.toString(value));
                if (!cmake.containsKey("CMAKE_CXX_STANDARD_REQUIRED")) settings.put("CMAKE_CXX_STANDARD_REQUIRED", "ON");
            });
            settings.put("JP_NAME", model.library());
            if (debugSymbols != DebugSymbols.TOOLCHAIN) settings.put("JP_DEBUG_SYMBOLS", debugSymbols.name());
            for (var backend : LibraryBackend.values()) {
                settings.put("JP_" + backend.name(), backends.contains(backend) ? "ON" : "OFF");
            }
            settings.put("JP_TARGET", cmakeTarget);
            settings.put("JP_PROJECT", path(project));
            settings.put("JP_GENERATED", path(generated));
            settings.put("JP_LINKAGE", variant.getLinkage().toUpperCase(Locale.ROOT));
            settings.put("JP_DEPENDENCIES", path(new File(destination, "dependencies.cmake")));
            writeDependencies(stage, destination, dependencies);
            String selection = "";
            if (prebuilt.isEmpty() && !(additionalSources.isEmpty() && includes.isEmpty() && excludes.isEmpty())) {
                CMakeSourceSelection.write(stage.toPath().resolve("source-selection.cmake"), sourceDirectories(directory), includes, excludes);
                selection = path(new File(destination, "source-selection.cmake"));
            }
            settings.put("JP_SOURCE_SELECTION", selection);
            boolean web = variant.isWeb();
            if (web) settings.putAll(EmscriptenToolchain.settings(model));
            MobileToolchain.configure(platform, settings);
            String generator = web ? EmscriptenToolchain.generator(Builder.hostPlatform())
                    : MobileToolchain.mobile(platform) ? MobileToolchain.generator(platform) : null;
            CMakeProject.write(stage, settings, compilerOptions(), getConfiguration(), destination.getName(), generator, cmake);
        });
    }

    private String compilerOptions() {
        var options = new StringBuilder();
        var definitions = new LinkedHashMap<String, String>();
        for (var flag : flags) {
            String value = flag.value();
            if (flag.kind() == NativeFlag.Kind.CPP_STANDARD) continue;
            if (flag.kind() == NativeFlag.Kind.DEFINE) {
                definitions.put(value.substring(0, value.indexOf('=')), value);
                continue;
            }
            String command = switch (flag.kind()) {
                case C -> "list(APPEND jp_c_flags ";
                case CPP -> "list(APPEND jp_cxx_flags ";
                case LINK -> "add_link_options(";
                default -> throw new IllegalStateException("Unexpected flag " + flag.kind());
            };
            options.append(command).append(CMakeProject.literal(value.replace(";", "\\;"))).append(")\n");
        }
        for (String definition : definitions.values()) {
            options.append("add_compile_definitions(").append(CMakeProject.literal(definition.replace(";", "\\;"))).append(")\n");
        }
        return options.toString();
    }

    private static String path(File file) {
        return file.getAbsoluteFile().toPath().normalize().toString().replace(File.separatorChar, '/');
    }

    public File build(File directory, File generated, Collection<? extends File> dependencies, File destination, File work) {
        return build(directory, generated, dependencies, destination, work, new File(work, "project"));
    }

    File build(File directory, File generated, Collection<? extends File> dependencies, File destination, File work, File project) {
        var protectedInputs = inputs(directory, generated, dependencies);
        BuildFiles.protectInputs(project, protectedInputs);
        protectedInputs.add(project);
        protectedInputs.add(work);
        BuildFiles.protectInputs(destination, protectedInputs);
        return BuildFiles.exclusive(projectLock(project), () -> {
            writeProject(directory, generated, dependencies, project);
            return compileWithLock(project, generated, destination, work);
        });
    }

    public File compileProject(File project, File generated, File destination, File work) {
        BuildFiles.protectInputs(destination, List.of(project, generated, work));
        return BuildFiles.exclusive(projectLock(project), () -> compileWithLock(project, generated, destination, work));
    }

    private File compileWithLock(File project, File generated, File destination, File work) {
        return BuildFiles.exclusive(new File(work, ".native-build.lock"), () -> compile(project, generated, destination, work));
    }

    private File compile(File project, File generated, File destination, File work) throws IOException {
        var model = RecipeIO.read(generated.toPath().resolve("recipe/binding.json"));
        String host = Builder.hostPlatform();
        var obj = new File(work, "objects");
        var configure = new ArrayList<>(List.of("cmake", "-S", project.getAbsolutePath(), "-B", obj.getAbsolutePath()));
        Map<String, String> environment;
        if (variant.isWeb()) {
            configure.addAll(List.of("-G", EmscriptenToolchain.generator(host)));
            environment = EmscriptenToolchain.environmentForBuild();
        } else {
            if (MobileToolchain.mobile(platform)) {
                if (platform.startsWith("ios-") && !host.startsWith("macos-"))
                    throw new IllegalStateException("Building " + platform + " requires macOS and Xcode");
                configure.addAll(List.of("-G", MobileToolchain.generator(platform)));
            }
            environment = Map.of();
        }
        // CMake keeps -D arguments across reconfigures. Unset only definitions this build stopped supplying.
        var previous = work.toPath().resolve("cmake-definitions.txt");
        if (Files.isRegularFile(previous)) {
            for (String key : Files.readAllLines(previous)) {
                if (!cmake.containsKey(key)) configure.add("-U" + key);
            }
        }
        cmake.forEach((name, value) -> configure.add("-D" + name + "=" + value));
        BuildProcess.run(configure, environment);
        if (!cmake.isEmpty() || Files.exists(previous)) Files.write(previous, cmake.keySet());
        BuildProcess.run(CMakeProject.command("--build", obj.getAbsolutePath(), getConfiguration(), "--parallel", "4"), environment);
        // Multi-config generators can choose different defaults for build and install.
        String config = Files.readString(obj.toPath().resolve("jparser-configuration.txt")).strip();
        return BuildFiles.publish(destination, stage -> {
            BuildProcess.run(CMakeProject.command("--install", obj.getAbsolutePath(), config, "--prefix", CMakeImports.path(stage)), environment);
            if (variant.getLinkage().equals("static")) {
                var settings = flags.stream().filter(f -> f.kind() == NativeFlag.Kind.LINK).map(NativeFlag::value).toList();
                Files.write(stage.toPath().resolve("link-options.txt"), settings);
                var abiFlags = flags.stream().map(NativeFlag::value).filter(v -> v.equals("-pthread") || v.equals("-matomics") || v.equals("-fwasm-exceptions")
                        || v.startsWith("-sWASM_LEGACY_EXCEPTIONS") || v.startsWith("-sMEMORY64") || v.startsWith("-sSHARED_MEMORY") || v.startsWith("-sUSE_PTHREADS")
                        || v.startsWith("-sPTHREADS")).distinct().sorted().toList();
                Files.write(stage.toPath().resolve("abi-options.txt"), abiFlags);
                if (!variant.isWeb()) {
                    var bridge = stage.toPath().resolve("bridge");
                    Files.createDirectories(bridge);
                    var definitions = new LinkedHashMap<String, String>();
                    for (var flag : flags) {
                        if (flag.kind() == NativeFlag.Kind.DEFINE) {
                            definitions.put(flag.value().substring(0, flag.value().indexOf('=')), flag.value());
                        }
                    }
                    Files.write(bridge.resolve("definitions.txt"), definitions.values());
                    Files.write(bridge.resolve("cpp-options.txt"), flags.stream()
                            .filter(flag -> flag.kind() == NativeFlag.Kind.CPP).map(NativeFlag::value).toList());
                }
            }
            if (!variant.getLinkage().equals("web")) new NativeSdkPackage(model, variant.isWeb() ? "web" : platform, variant.getLinkage(), config, features).assemble(stage, obj);
        });
    }

    private void writeDependencies(File stage, File destination, Collection<? extends File> archives) throws IOException {
        var unpacked = new File(stage, "prerequisites");
        var installed = new File(destination, "prerequisites");
        String imports;
        if (variant.isWeb()) {
            NativeSdkArchives.unpackHeaders(archives, unpacked);
            imports = "set(JP_DEPENDENCY_INCLUDES " + CMakeProject.literal(path(new File(installed, "include"))) + ")\n";
        } else {
            var sdks = NativeSdkArchives.unpack(archives, unpacked, variant.getLinkage(), Map.of(), platform);
            String names = sdks.stream().map(sdk -> "jp_sdk_" + sdk.name()).collect(Collectors.joining(" "));
            imports = CMakeImports.render(sdks, installed) + "set(JP_LIBRARIES " + names + ")\n";
        }
        Files.writeString(stage.toPath().resolve("dependencies.cmake"), imports);
    }
}
