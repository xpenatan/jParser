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
        public Target(LibraryBackend backend, String platform, NativeVariant variant) {
            this(backend, platform, variant, "");
        }
    }

    /** This is also the complete request passed to the Gradle generation task. */
    public record Bindings(File directory, LibraryDefinition definition, LibraryPublication publication, File core,
                           Map<LibraryBackend, File> roots, Set<LibraryBackend> backends)
            implements Serializable {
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
            if (request.variant() == NativeVariant.STATIC_DEBUG || request.variant() == NativeVariant.SHARED_DEBUG) continue;
            String classifier = request.classifier(backend);
            boolean extra = request.mobile() || request.variant() == NativeVariant.WEB_STATIC;
            String name = extra ? Character.toLowerCase(request.label().charAt(0)) + request.label().substring(1)
                    : switch (backend) {
                        case WEB -> "wasm";
                        case CPP -> request.variant().getDirectoryName() + "Sdk";
                        case FFM, JNI -> "desktop";
                    };
            result.add(new Payload(name, classifier, bindings.definition().library() + "-" + backend.getDirectory(),
                    request.producerTask(), nativeArchive(request, backend, request.install()), extra, request.platform(),
                    request.blockName(), backend.nativeClassifier(request.variant(), request.platform())));
        }
        return List.copyOf(result);
    }

    /** One actual native compile, shared only when the complete native inputs agree. */
    public record Request(String label, String component, NativeBuild build, Set<LibraryBackend> backends,
                          File project, File install, File work, List<String> dependencies, List<String> prerequisites,
                          String blockName) {
        public String platform() { return build.getPlatform(); }
        public NativeVariant variant() { return build.getVariant(); }
        public boolean mobile() { return MobileToolchain.mobile(platform()); }

        /** Identical native inputs use one of the selected backends, in stable enum order. */
        public String taskName(String action) {
            String block = EnumSet.copyOf(backends).iterator().next().getDirectory();
            if (!blockName.isEmpty()) block += "_" + blockName;
            String target = mobile() || variant() == NativeVariant.WEB_STATIC ? "_" + platform().replace('-', '_') : "";
            String output = switch (variant()) {
                case WEB -> "wasm";
                case WEB_STATIC -> "static";
                default -> variant().getDirectoryName();
            };
            return block + target + "_" + action + "_" + output;
        }

        public String producerTask() { return taskName("compile"); }
        public String classifier(LibraryBackend backend) {
            return backend.nativeClassifier(variant(), platform()) + (blockName.isEmpty() ? "" : "-" + blockName);
        }
    }

    private final Bindings bindings;
    private final File generated;
    private final File headers;
    private final List<Target> targets;
    private final List<Request> requests;

    LibraryPlan(Builder builder, File output, File core, Map<LibraryBackend, File> roots, LibraryTargets.Selection selection) {
        String host = Builder.hostPlatform();
        List<Target> selected;
        if (selection == null) {
            var legacy = new LibraryTargets.Selection();
            String os = host.split("-")[0];
            legacy.jni.select(os, t -> {});
            legacy.ffm.select(os, t -> {});
            legacy.cpp.select(os, t -> { t.staticLibrary(); t.sharedLibrary(); });
            legacy.cpp.web();
            legacy.web.select("web", t -> {});
            selected = legacy.resolve();
        } else selected = selection.resolve();
        targets = List.copyOf(selected);
        var adapters = EnumSet.noneOf(LibraryBackend.class);
        for (var target : targets) adapters.add(target.backend());
        bindings = new Bindings(builder.getDirectory(), builder.definition(), builder.getPublication(), core, roots, adapters);
        generated = new File(output, "generated/jparser");
        headers = builder.publicHeaders();
        requests = resolve(builder, output, host);
    }

    public List<Target> targets() { return targets; }
    public Bindings bindings() { return bindings; }

    /** Desktop requests for this host and all declared cross-compilation requests. */
    public List<Request> requests() { return requests; }

    /** Human-readable, reproducible inventory of selections, native inputs and classified outputs. */
    public List<String> describe() {
        List<String> lines = new ArrayList<>();
        for (var target : targets) {
            String name = target.backend().getModuleName();
            if (!target.blockName().isEmpty()) name += "." + target.blockName();
            if (target.backend() != LibraryBackend.WEB) name += "." + target.platform();
            lines.add("target " + name + " " + target.variant());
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
        return lines.stream().sorted().toList();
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
                bindings.sources(), bindings.definition().webHost());
    }

    public Target require(LibraryBackend backend, String platform, NativeVariant variant) {
        return require(new Target(backend, platform, variant));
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
        if (!requests.contains(request)) throw new IllegalArgumentException("Native request belongs to another plan");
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
        return artifacts().nativePackage(backend, request.variant(), installed, request.platform(), request.classifier(backend));
    }

    private static List<String> platforms(Target target, String host) {
        if (target.variant().isWeb()) return List.of("web");
        return switch (target.platform()) {
            case "android" -> MobileToolchain.ANDROID;
            case "ios" -> MobileToolchain.IOS;
            default -> host.startsWith(target.platform() + "-") ? List.of(host) : List.of();
        };
    }

    private record Group(NativeBuild build, Set<LibraryBackend> backends, String blockName) {}

    private List<Request> resolve(Builder builder, File output, String host) {
        var groups = new ArrayList<Group>();
        for (var target : targets) {
            for (var platform : platforms(target, host)) {
                var variants = new ArrayList<>(List.of(target.variant()));
                if (target.blockName().isEmpty() && platform.equals(host)) variants.add(target.variant() == NativeVariant.STATIC
                        ? NativeVariant.STATIC_DEBUG : NativeVariant.SHARED_DEBUG);
                for (var variant : variants) {
                    var build = builder.compileRequest(target, platform, variant);
                    var group = target.blockName().isEmpty() ? groups.stream()
                            .filter(g -> g.blockName().isEmpty() && g.build().sameInputs(build)).findFirst().orElse(null) : null;
                    if (group == null) groups.add(new Group(build, EnumSet.of(target.backend()), target.blockName()));
                    else group.backends().add(target.backend());
                }
            }
        }
        var result = new ArrayList<Request>();
        for (var group : groups) {
            var build = group.build();
            String platform = build.getPlatform();
            NativeVariant variant = build.getVariant();
            boolean named = !group.blockName().isEmpty();
            boolean split = !named && groups.stream().anyMatch(g -> g != group && g.blockName().isEmpty()
                    && g.build().getPlatform().equals(platform) && g.build().getVariant() == variant);
            String role = split && !group.backends().contains(LibraryBackend.CPP) ?
                    group.backends().iterator().next().getDirectory() : "";
            boolean mobile = !variant.isWeb() && !platform.equals(host);
            String prefix = (mobile ? platform + "-" : "") + (role.isEmpty() ? "" : role + "-");
            String folder = prefix + variant.getDirectoryName();
            String label = java.util.Arrays.stream(prefix.split("[-_]")).filter(s -> !s.isBlank())
                    .map(s -> s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1)).collect(Collectors.joining()) + variant.getTaskSuffix();
            if (named) {
                String scope = group.backends().iterator().next().getDirectory() + "_" + group.blockName();
                folder = scope + "/" + folder;
                label = scope + "_" + label;
            }
            String component = variant.isWeb() ? variant.getComponent() :
                    "native-" + platform + "-" + (role.isEmpty() ? "" : role + "-") + variant.getClassifier();
            var deps = dependencies(component);
            var prerequisites = variant.isWeb() && variant.getLinkage().equals("static") ? dependencies("headers") : deps;
            var bridges = EnumSet.copyOf(group.backends());
            if (!named && variant.getLinkage().equals("static") && platform.equals(host)) {
                // Combined desktop runtimes consume the matching adapter sources from the static SDK.
                for (var other : groups) {
                    if (other.blockName().isEmpty() && other.build().getPlatform().equals(platform))
                        bridges.addAll(other.backends());
                }
            }
            File install = !named && prefix.isEmpty() ? builder.nativeInstallDirectory(variant) : new File(output, "jParser/" + folder);
            if (named && variant == NativeVariant.WEB) {
                install = new File(builder.nativeInstallDirectory(variant).getParentFile(), folder);
            }
            result.add(new Request(label, component, build.withBackends(bridges), Set.copyOf(group.backends()),
                    new File(output, "cmake/" + folder), install, new File(output, "tmp/native/" + folder),
                    deps, prerequisites, group.blockName()));
        }
        return List.copyOf(result);
    }

    private List<String> dependencies(String component) {
        return bindings.definition().dependencies().stream().map(d -> LibraryPublication.dependencyArtifact(d, component)).toList();
    }
}
