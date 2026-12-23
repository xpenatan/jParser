package com.github.xpenatan.jparser.builder;

import com.github.xpenatan.jparser.builder.cmake.MobileToolchain;
import com.github.xpenatan.jparser.builder.io.BuildFiles;
import com.github.xpenatan.jparser.builder.tool.LibraryBackend;
import com.github.xpenatan.jparser.model.LibraryDefinition;
import java.io.File;
import java.io.Serializable;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.jar.JarFile;
import java.util.stream.Collectors;

/** Resolved library outputs. Planning never starts a compiler or looks for an SDK. */
public final class LibraryPlan {
    public record Target(LibraryBackend backend, String platform, NativeVariant variant, String blockName) implements Serializable {
        public Target { blockName = LibraryTargets.blockName(blockName); }
    }

    /** This is also the complete request passed to the Gradle generation task. */
    public record Bindings(File directory, LibraryDefinition definition, LibraryPublication publication, File core,
                           Map<LibraryBackend, File> roots, Set<LibraryBackend> backends, File output)
            implements Serializable {
        public Bindings(File directory, LibraryDefinition definition, LibraryPublication publication, File core,
                        Map<LibraryBackend, File> roots, Set<LibraryBackend> backends) {
            this(directory, definition, publication, core, roots, backends, new File(directory, "build"));
        }

        public File ffmMapping() { return new File(output, "reports/jparser/ffm/FFMGlue.mapping.txt"); }

        public boolean writesFfmMapping() {
            var settings = definition.settings();
            return backends.contains(LibraryBackend.FFM) && settings != null && settings.symbolMap();
        }

        public boolean current(File generated) {
            String name = definition.library();
            return writesFfmMapping() == ffmMapping().isFile()
                    && ModuleJavaSources.current(name, core, generated, "core")
                    && sources().entrySet().stream().allMatch(entry ->
                            ModuleJavaSources.current(name, entry.getValue(), generated, entry.getKey().getDirectory()));
        }

        public Bindings {
            roots = Map.copyOf(roots);
            backends = Set.copyOf(backends);
        }

        public Map<LibraryBackend, File> sources() {
            var selected = new EnumMap<LibraryBackend, File>(LibraryBackend.class);
            for (var backend : backends) selected.put(backend, roots.get(backend));
            return selected;
        }

        public File generate(File destination) { return LibraryBindings.generate(this, destination); }
    }

    /** Descriptor for one classified native JAR on a binding publication. */
    public record Payload(String name, String classifier, String artifact, String producerTask, LibraryArchive archive,
                          boolean optional, String platform, String blockName, String baseClassifier) {}

    /** Only classified outputs marked by this SDK, in the same module and version, are eligible for removal. */
    public record Classifiers(String library, String version, Set<String> selected) implements Serializable {
        public Classifiers { selected = Set.copyOf(selected); }

        public void removeObsolete(Map<LibraryBackend, String> directories) {
            directories.forEach((backend, directory) -> {
                String artifact = library + "-" + backend.getDirectory();
                String prefix = artifact + "-" + version + "-";
                var archives = new File(directory).listFiles(file -> file.isFile() && file.getName().startsWith(prefix)
                        && file.getName().endsWith(".jar") && !Files.isSymbolicLink(file.toPath()));
                if (archives == null) return;
                for (var archive : archives) {
                    String name = archive.getName();
                    String key = artifact + ":" + name.substring(prefix.length(), name.length() - 4);
                    if (selected.contains(key)) continue;
                    BuildFiles.io(() -> {
                        try (var jar = new JarFile(archive)) {
                            var manifest = jar.getManifest();
                            if (manifest == null || !key.equals(manifest.getMainAttributes().getValue(LibraryArchive.CLASSIFIER))) return false;
                        } catch (java.util.zip.ZipException unrelated) {
                            return false;
                        }
                        return Files.deleteIfExists(archive.toPath());
                    });
                }
            });
        }
    }

    public Classifiers classifiers() {
        var selected = new LinkedHashSet<String>();
        for (var backend : bindings.backends()) {
            for (var payload : payloads(backend)) selected.add(payload.artifact() + ":" + payload.classifier());
        }
        return new Classifiers(bindings.definition().library(), bindings.publication().version(), selected);
    }

    public List<Payload> payloads(LibraryBackend backend) {
        List<Payload> result = new ArrayList<>();
        for (var request : requests) {
            if (!request.backends().contains(backend)) continue;
            String classifier = request.classifier(backend);
            boolean extra = request.mobile() || request.variant().isWebSdk();
            String name = extra ? Character.toLowerCase(request.label().charAt(0)) + request.label().substring(1)
                    : switch (backend) {
                        case WEB -> "wasm";
                        case CPP -> request.variant().getDirectoryName() + "Sdk";
                        case FFM, JNI -> request.variant() == NativeVariant.STATIC ? "staticSdk" : "desktop";
                    };
            result.add(new Payload(name, classifier, bindings.definition().library() + "-" + backend.getDirectory(),
                    request.producerTask(), nativeArchive(request, backend, request.install()), extra, request.platform(),
                    request.blockName(), request.baseClassifier(backend)));
        }
        return List.copyOf(result);
    }

    /** One independently configured native output. */
    public record Request(String label, String component, NativeBuild build, Set<LibraryBackend> backends,
                          File project, File install, File work, List<String> dependencies, List<String> prerequisites,
                          String blockName, boolean primary) {
        public String platform() { return build.getPlatform(); }
        public NativeVariant variant() { return build.getVariant(); }
        public boolean mobile() { return MobileToolchain.mobile(platform()); }
        public boolean foreignDesktop() {
            return !mobile() && !variant().isWeb() && !platform().equals(Builder.hostPlatform());
        }

        public String taskName(String action) {
            String block = EnumSet.copyOf(backends).iterator().next().getDirectory();
            block += "_" + blockName;
            String target = mobile() || foreignDesktop() || variant().isWebSdk() ? "_" + platform().replace('-', '_') : "";
            if (backends.contains(LibraryBackend.CPP)) return block + target + "_" + action;
            String output = switch (variant()) {
                case WEB -> "wasm";
                case WEB_STATIC -> "static";
                default -> variant().getDirectoryName();
            };
            return block + target + "_" + action + "_" + output;
        }

        /** Leave resolved dependency imports in an existing build project untouched. */
        public File exportProject() {
            return prerequisites.isEmpty() ? project : new File(project.getParentFile(), project.getName() + "-export");
        }

        public String producerTask() { return taskName("compile"); }
        String baseClassifier(LibraryBackend backend) {
            if (backend == LibraryBackend.WEB && (build.webSide() || build.webMain())) return "wasm-shared";
            return backend.nativeClassifier(variant(), platform());
        }

        public String classifier(LibraryBackend backend) {
            String base = baseClassifier(backend);
            if (primary || backend == LibraryBackend.WEB && base.equals("wasm-" + blockName)) return base;
            return base + "-" + blockName;
        }
    }

    private final Bindings bindings;
    private final File generated;
    private final File headers;
    private final List<Target> targets;
    private final List<Request> projects;
    private final List<Request> requests;
    private final List<LibraryTask> tasks;

    LibraryPlan(Builder builder, File output, File core, Map<LibraryBackend, File> roots, LibraryTargets.Selection selection) {
        String host = Builder.hostPlatform();
        targets = selection == null ? List.of() : List.copyOf(selection.resolve());
        var adapters = EnumSet.noneOf(LibraryBackend.class);
        for (var target : targets) adapters.add(target.backend());
        bindings = new Bindings(builder.getDirectory(), builder.definition(adapters.contains(LibraryBackend.FFM)), builder.getPublication(), core, roots, adapters, output);
        generated = new File(output, "generated/jparser");
        headers = builder.publicHeaders();
        projects = resolve(builder, output, host, selection);
        var webClassifiers = new java.util.HashSet<String>();
        for (var project : projects) {
            if (project.variant() == NativeVariant.WEB && !webClassifiers.add(project.classifier(LibraryBackend.WEB)))
                throw new IllegalArgumentException("Duplicate web classifier " + project.classifier(LibraryBackend.WEB));
        }
        tasks = LibraryTask.resolve(projects, selection);
        // Foreign desktop projects are exportable but must never produce local classifiers.
        requests = projects.stream().filter(request -> !request.foreignDesktop()).toList();
    }

    public List<Target> targets() { return targets; }
    public Bindings bindings() { return bindings; }
    public File generatedDirectory() { return generated; }

    /** Maven coordinates required when compiling or publishing the generated API. */
    public List<String> apiDependencies(String toolVersion) {
        var result = new ArrayList<String>();
        result.add("com.github.xpenatan.jParser:api-core:" + toolVersion);
        result.add("com.github.xpenatan.jParser:loader-core:" + toolVersion);
        for (var dependency : bindings.definition().dependencies()) result.add(dependency.api());
        return List.copyOf(result);
    }

    /** Dependencies of a binding and the subset needed by its native classifiers. */
    public record Dependencies(List<String> api, List<String> runtime, List<String> upstream) {}

    public List<String> upstreamDependencies(String component) {
        return bindings.definition().dependencies().stream()
                .map(it -> LibraryPublication.dependencyArtifact(it, component)).toList();
    }

    public Dependencies dependencies(LibraryBackend backend, String toolVersion, String teaVmVersion, String jnativeVersion) {
        var upstream = upstreamDependencies(backend.getDirectory());
        var api = new ArrayList<String>();
        String loader = backend == LibraryBackend.WEB ? "loader-web" : "loader-core";
        api.add("com.github.xpenatan.jParser:api-core:" + toolVersion);
        api.add("com.github.xpenatan.jParser:" + loader + ":" + toolVersion);
        api.addAll(upstream);
        if (backend == LibraryBackend.CPP) api.add("com.github.xpenatan.jNative:jnative-interop:" + jnativeVersion);
        List<String> runtime = switch (backend) {
            case WEB -> List.of("org.teavm:teavm-jso:" + teaVmVersion, "org.teavm:teavm-jso-apis:" + teaVmVersion);
            case CPP -> List.of();
            case JNI, FFM -> List.of("com.github.xpenatan.jParser:jvm:" + toolVersion);
        };
        return new Dependencies(List.copyOf(api), runtime, upstream);
    }

    /** Desktop requests for this host and all declared cross-compilation requests. */
    public List<Request> requests() { return requests; }
    public List<LibraryTask> tasks() { return tasks; }

    /** Export selected projects without resolving native dependencies, compiling or changing archives. */
    public List<File> generateProjects(Collection<Request> selected) {
        if (selected.isEmpty() || !projects.containsAll(selected))
            throw new IllegalArgumentException("Select native requests from this plan");
        var directory = bindings.generate(generated);
        return selected.stream().distinct().map(request ->
                request.build().generateCMake(bindings.directory(), directory, List.of(), request.exportProject())).toList();
    }

    /** Human-readable, reproducible inventory of selections, native inputs and classified outputs. */
    public List<String> describe() {
        List<String> lines = new ArrayList<>();
        for (var target : targets) {
            String name = target.backend().getModuleName();
            name += "." + target.blockName();
            if (target.backend() != LibraryBackend.WEB) name += "." + target.platform();
            lines.add("target " + name + " " + target.variant());
        }
        for (var task : tasks) {
            lines.add("task " + task.name() + (task.generateTask() ? " " + task.generateName() : ""));
        }
        for (var request : requests) {
            lines.add("build " + request.label() + " " + request.build().describe() + " component=" + request.component()
                    + " dependencies=" + request.dependencies() + " prerequisites=" + request.prerequisites());
        }
        for (var backend : bindings.backends()) {
            for (var payload : payloads(backend)) {
                var archive = payload.archive();
                lines.add("archive " + payload.artifact() + ":" + payload.classifier() + " from=" + payload.producerTask()
                        + " optional=" + payload.optional() + " manifest=" + new TreeMap<>(archive.getManifestAttributes())
                        + " inputs=" + archive.getInputs().stream().map(input -> {
                            var prefix = input.prefix().isEmpty() ? "" : input.prefix() + "/";
                            return prefix + (input.fileName() == null ? input.source().getName() : input.fileName());
                        }).sorted().toList());
            }
        }
        // Keep a single record per line even when a project contains literal multiline CMake.
        return lines.stream().map(line -> line.replace("\r", "\\r").replace("\n", "\\n")).sorted().toList();
    }

    public File generateBindings() {
        var directory = bindings.generate(generated);
        var archives = new EnumMap<LibraryBackend, String>(LibraryBackend.class);
        bindings.roots().forEach((backend, root) -> {
            var path = root.toPath();
            if (path.endsWith("src/main/java")) {
                archives.put(backend, path.getParent().getParent().getParent().resolve("build/libs").toString());
            }
        });
        classifiers().removeObsolete(archives);
        return directory;
    }
    public LibraryArtifacts artifacts() { return artifacts(generated); }

    public LibraryArtifacts artifacts(File directory) {
        return new LibraryArtifacts(bindings.definition().library(), directory, headers, bindings.core(),
                bindings.sources(), this);
    }

    public Target require(LibraryBackend backend, String name, String platform, NativeVariant variant) {
        return require(new Target(backend, platform, variant, LibraryTargets.blockName(name)));
    }

    private Target require(Target target) {
        if (!targets.contains(target)) throw new IllegalArgumentException("Undeclared library target " + target);
        return target;
    }

    public Request request(Target target, String architecture) {
        if (!targets.contains(target)) throw new IllegalArgumentException("Undeclared library target " + target);
        String os = target.variant().isWeb() ? "web" : target.platform();
        var selected = requests.stream().filter(r -> r.backends().contains(target.backend()) && r.variant() == target.variant()
                && r.blockName().equals(target.blockName())
                && (r.platform().equals(os) || r.platform().startsWith(os + "-"))
                && (architecture == null || r.platform().equals(os + "-" + architecture))).toList();
        if (selected.size() != 1) throw new IllegalArgumentException("Select a supported host or architecture for " + target
                + ". Available targets " + selected.stream().map(Request::platform).toList());
        return selected.get(0);
    }

    public File buildNative(Target target, File generated, Collection<? extends File> dependencies) {
        return buildNative(request(target, null), generated, dependencies);
    }

    public File buildNative(Request request, File generated, Collection<? extends File> dependencies) {
        if (!projects.contains(request)) throw new IllegalArgumentException("Native request belongs to another plan");
        var base = bindings.directory().toPath();
        var inputs = dependencies.stream().map(file -> base.resolve(file.toPath()).normalize().toFile()).toList();
        return request.build().build(bindings.directory(), generated, inputs, request.install(), request.work(), request.project());
    }

    public LibraryArchive nativeArchive(Target target, File installed) {
        return nativeArchive(request(target, null), target.backend(), installed);
    }

    public LibraryArchive nativeArchive(Request request, LibraryBackend backend, File installed) {
        if (!requests.contains(request) || !request.backends().contains(backend))
            throw new IllegalArgumentException("Unselected native archive " + backend + "/" + request.label());
        if (backend == LibraryBackend.WEB) {
            var web = artifacts().webResources(installed, !request.build().webSide());
            String artifact = bindings.definition().library() + "-web";
            var attributes = new TreeMap<String, String>();
            attributes.put("JParser-Web-Provider", bindings.publication().coordinate(artifact));
            if (request.build().webMain()) attributes.put("JParser-Web-Main", "true");
            return new LibraryArchive(web.getInputs(), attributes).classified(artifact, request.classifier(backend));
        }
        return artifacts().nativePackage(backend, request.variant(), installed, request.platform(), request.classifier(backend));
    }

    private static List<String> platforms(Target target, LibraryTargets.Selection selection) {
        if (target.variant().isWeb()) return List.of("web");
        var options = selection.options(target, new NativeBuildOptions());
        Collection<String> architectures = options.architectures.isEmpty()
                ? Builder.defaultArchitectures(target.platform()) : options.architectures;
        if (architectures.isEmpty()) {
            throw new IllegalArgumentException(target.backend().getDirectory() + "(" + target.blockName() + ")."
                    + target.platform() + " requires architectures(...)");
        }
        return architectures.stream().map(arch -> target.platform() + "-" + arch).toList();
    }

    private record Group(NativeBuild build, LibraryBackend backend, String blockName, boolean primary) {}

    private List<Request> resolve(Builder builder, File output, String host, LibraryTargets.Selection selection) {
        var groups = new ArrayList<Group>();
        for (var target : targets) {
            for (var platform : platforms(target, selection)) {
                var build = builder.compileRequest(target, platform, target.variant());
                if (target.backend() == LibraryBackend.WEB) {
                    var definition = bindings.definition();
                    if (build.webSide() && build.webMain() || definition.webMain() && !build.webMain()
                            || !definition.webHost().isEmpty() && !build.webSide()) {
                        throw new IllegalArgumentException("Incompatible MAIN_MODULE or SIDE_MODULE flags for " + target);
                    }
                }
                groups.add(new Group(build, target.backend(), target.blockName(), selection.primary(target)));
            }
        }
        var result = new ArrayList<Request>();
        for (var group : groups) {
            var build = group.build();
            String platform = build.getPlatform();
            NativeVariant variant = build.getVariant();
            String role = group.primary() && (group.backend() == LibraryBackend.JNI || group.backend() == LibraryBackend.FFM)
                    ? group.backend().getDirectory() : "";
            boolean qualified = !variant.isWeb() && !platform.equals(host);
            String prefix = (qualified ? platform + "-" : "") + (role.isEmpty() ? "" : role + "-");
            String folder = prefix + variant.getDirectoryName();
            String label = java.util.Arrays.stream(prefix.split("[-_]")).filter(s -> !s.isBlank())
                    .map(s -> s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1)).collect(Collectors.joining()) + variant.getTaskSuffix();
            if (!group.primary()) {
                String scope = group.backend().getDirectory() + "_" + group.blockName();
                folder = scope + "/" + folder;
                label = scope + "_" + label;
            }
            String component = variant.isWeb() ? variant.getComponent() :
                    "native-" + platform + "-" + (role.isEmpty() ? "" : role + "-") + variant.getClassifier();
            if (!group.primary() && !variant.isWeb()) component += "-" + group.backend().getDirectory() + "-" + group.blockName();
            if (!group.primary() && variant.isWebSdk()) component += "-" + group.blockName();
            var deps = dependencies(component);
            var prerequisites = variant.isWebSdk() ? dependencies("headers") : deps;
            for (var bridge : build.getBackends()) {
                if (bridge != group.backend() && !bindings.backends().contains(bridge))
                    throw new IllegalArgumentException("includeBridge requires a configured " + bridge + " binding");
            }
            File install = group.primary() && prefix.isEmpty() ? builder.baseInstallDirectory(variant) : new File(output, "jParser/" + folder);
            if (!group.primary() && variant == NativeVariant.WEB) {
                install = new File(builder.baseInstallDirectory(variant).getParentFile(), folder);
            }
            result.add(new Request(label, component, build, Set.of(group.backend()),
                    new File(output, "cmake/" + folder), install, new File(output, "tmp/native/" + folder),
                    deps, prerequisites, group.blockName(), group.primary()));
        }
        return List.copyOf(result);
    }

    private List<String> dependencies(String component) {
        return bindings.definition().dependencies().stream().map(d -> LibraryPublication.dependencyArtifact(d, component)).toList();
    }
}
