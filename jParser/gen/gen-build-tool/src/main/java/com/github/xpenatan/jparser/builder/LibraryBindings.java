package com.github.xpenatan.jparser.builder;

import com.github.xpenatan.jparser.builder.io.BuildFiles;
import com.github.xpenatan.jparser.builder.tool.LibraryBackend;
import com.github.xpenatan.jparser.generator.BindingVerifier;
import com.github.xpenatan.jparser.generator.CommonGenerator;
import com.github.xpenatan.jparser.model.LibraryDefinition;
import com.github.xpenatan.jparser.model.LibraryReader;
import com.github.xpenatan.jparser.model.Recipe;
import com.github.xpenatan.jparser.model.RecipeIO;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumMap;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.zip.ZipFile;

/** Generation and verification of the portable API, recipe, ABI and library-side adapters. */
public final class LibraryBindings {
    private LibraryBindings() {}

    public static File generate(File directory, LibraryDefinition definition, LibraryPublication publication, File destination) {
        return generate(directory, definition, publication, destination, directory.toPath().resolve(Builder.DEFAULT_CORE_PATH).normalize().toFile());
    }

    public static File generate(File directory, LibraryDefinition definition, LibraryPublication publication, File destination, File core) {
        return generate(directory, definition, publication, destination, core, Map.of());
    }

    public static File generate(File directory, LibraryDefinition definition, LibraryPublication publication, File destination,
                                File core, Map<LibraryBackend, ? extends File> adapters) {
        var sources = new EnumMap<LibraryBackend, File>(LibraryBackend.class);
        sources.putAll(adapters);
        return generate(new LibraryPlan.Bindings(directory, definition, publication, core, sources, sources.keySet()), destination);
    }

    static File generate(LibraryPlan.Bindings request, File destination) {
        var directory = request.directory();
        var definition = request.definition();
        var core = request.core();
        var sources = request.sources();
        var roots = new ArrayList<File>();
        roots.add(core);
        roots.addAll(sources.values());
        var base = directory.toPath().resolve(definition.base()).toFile();
        var inputs = new ArrayList<File>(roots);
        inputs.add(directory);
        inputs.add(base);
        if (definition.idl() != null) inputs.add(directory.toPath().resolve(definition.idl()).toFile());
        BuildFiles.protectInputs(destination, inputs);
        for (int index = 0; index < roots.size(); index++) {
            var others = new ArrayList<File>(roots);
            others.remove(index);
            others.add(destination);
            others.add(base);
            BuildFiles.protectInputs(roots.get(index), others);
        }
        var bindings = BuildFiles.io(() -> LibraryReader.readBindings(directory.toPath(), definition));
        var recipe = bindings.recipe();
        return BuildFiles.exclusive(new File(directory, "build/.jparser-core.lock"), () -> BuildFiles.temporary(temporary ->
                BuildFiles.publish(destination, true, stage -> {
                    var binder = bindings.binderInput();
                    if (binder != null) {
                        Path input = Files.createDirectories(stage.toPath().resolve("webidl"));
                        Files.writeString(input.resolve("library.idl"), binder.idl());
                        var includes = recipe.cppIncludes().stream().map(header -> "#include " + header + "\n").collect(Collectors.joining());
                        String sdkHeader = binder.cppAliases().isEmpty() ? "" : "#include <jparser/NativeTypes.hpp>\n";
                        Files.writeString(input.resolve("check.cpp"), sdkHeader + includes + binder.cppAliases() + "#include \"binder.cpp\"\n");
                    }
                    generateOutputs(recipe, request.publication(), core, sources, temporary, stage);
                    Path report = request.ffmMapping().toPath();
                    if (request.writesFfmMapping()) {
                        var rows = recipe.operations().stream().filter(op -> op.block("FFM","REMOVE") == null
                                && com.github.xpenatan.jparser.generator.Sources.replacement(op, "FFM") == null)
                                .map(op -> recipe.ffmSymbol(op) + " = " + recipe.ownerPackage(op.owner()) + "." + op.owner() + "#" + op.name() + op.descriptor())
                                .sorted().toList();
                        Files.createDirectories(report.getParent());
                        Files.write(report, rows);
                    } else Files.deleteIfExists(report);
                    for (var entry : request.roots().entrySet()) {
                        var backend = entry.getKey();
                        if (!sources.containsKey(backend) && new File(destination, "api/" + backend.getDirectory() + "-sources.sha256").isFile()) {
                            for (var file : ModuleJavaSources.ownedFiles(recipe.library(), entry.getValue())) Files.delete(file.toPath());
                        }
                    }
                })));
    }

    private static void generateOutputs(Recipe recipe, LibraryPublication publication, File core, Map<LibraryBackend, ? extends File> adapters,
                                        File temporary, File stage) throws IOException {
        var generated = new File(temporary, "core");
        new CommonGenerator().generate(recipe, stage.toPath(), generated.toPath());
        var installs = new ArrayList<ModuleJavaSources.Installation>();
        installs.add(ModuleJavaSources.prepare(recipe.library(), generated, core, stage, "core"));
        var header = stage.toPath().resolve("abi/include/" + recipe.abiHeader());
        for (var backend : adapters.keySet()) {
            String role = backend.getDirectory();
            var output = temporary.toPath().resolve(role);
            backend.getGenerator().generate(recipe, output);
            BindingVerifier.verify(recipe, backend.getHeading(), output, header);
            var nativeDir = Files.createDirectories(stage.toPath().resolve(role));
            try (var children = Files.list(output)) {
                for (var child : children.toList()) {
                    if (!child.getFileName().toString().equals("java")) BuildFiles.copyTree(child, nativeDir.resolve(child.getFileName()));
                }
            }
            installs.add(ModuleJavaSources.prepare(recipe.library(), output.resolve("java").toFile(), adapters.get(backend), stage, role));
        }
        Path resources = stage.toPath().resolve("api/resources");
        var marker = resources.resolve(LibraryArtifacts.MARKERS + "/" + recipe.library() + ".properties");
        Files.createDirectories(marker.getParent());
        var reference = publication.reference(recipe.library());
        String facade = recipe.javaPackage() + "." + recipe.facade();
        String dependencies = recipe.dependencies().stream().map(Recipe.Dependency::library).collect(Collectors.joining(","));
        Files.writeString(marker, """
                library=%s
                facade=%s
                group=%s
                version=%s
                api=%s
                recipe=%s
                abi=%s
                dependencies=%s
                apiFingerprint=%s
                webHost=%s
                webMain=%s
                """.formatted(reference.library(), facade, reference.group(), reference.version(), publication.apiArtifact(), reference.recipeArtifact(),
                recipe.abiFingerprint(), dependencies, recipe.apiFingerprint(), recipe.webHost(), recipe.webMain()));
        Path keepRules = resources.resolve("META-INF/proguard/jparser-" + recipe.library() + ".pro");
        Files.createDirectories(keepRules.getParent());
        Files.writeString(keepRules, "-keep,allowoptimization class " + facade + " { public <init>(); }\n");
        for (var install : installs) install.install();
    }

    public static void verify(File dir, Collection<? extends File> publishedSources) { verify(dir, publishedSources, Map.of()); }

    public static void verify(File dir, Collection<? extends File> publishedSources, Map<LibraryBackend, ? extends File> adapters) {
        BuildFiles.temporary(temporary -> {
            var recipe = RecipeIO.read(dir.toPath().resolve("recipe/binding.json"));
            var header = dir.toPath().resolve("abi/include/" + recipe.abiHeader());
            for (var backend : LibraryBackend.values()) {
                String folder = backend.getDirectory();
                if (!new File(dir, folder).isDirectory() && !adapters.containsKey(backend)) continue;
                var archive = publishedSources.stream().filter(f -> f.getName().contains("-" + folder + "-")).findFirst()
                        .orElseThrow(() -> new IllegalStateException("No published " + folder + " sources"));
                var copy = temporary.toPath().resolve(folder);
                BuildFiles.copyTree(dir.toPath().resolve(folder), copy);
                var javaRoot = copy.resolve("java");
                try (var zip = new ZipFile(archive)) {
                    if (adapters.containsKey(backend)) BuildFiles.copyTree(adapters.get(backend).toPath(), javaRoot);
                    else if (!Files.exists(javaRoot)) extractJavaSources(zip, copy);
                    if (new File(dir, "api/" + folder + "-sources.sha256").exists()
                            && !ModuleJavaSources.current(recipe.library(), javaRoot.toFile(), dir, folder)) {
                        throw new IllegalStateException("Changed " + folder + " module sources");
                    }
                    verifyArchive(zip, copy, "");
                    verifyArchive(zip, dir.toPath().resolve("abi"), "abi/");
                }
                String heading = backend.getHeading();
                BindingVerifier.verify(recipe, heading, copy, header);
                var source = com.github.xpenatan.jparser.generator.Sources.bindingFile(javaRoot, recipe);
                rejectChange(recipe, heading, copy, header, source, text -> text.replaceFirst("/\\*\\[-", "/*[ERASED;"));
                switch (backend) {
                    case CPP -> rejectChange(recipe, heading, copy, header, source,
                            text -> text.replace("@NativeImport(\"jp_jnative_" + recipe.library() + "_check_abi\")", "@NativeImport(\"unexpected_abi\")"));
                    case JNI -> rejectChange(recipe, heading, copy, header, copy.resolve("cpp/" + recipe.library() + "_jni.cpp"),
                            text -> text.replace("jclass) {\n", "jclass) {\n    (void)0;\n"));
                    case FFM -> rejectChange(recipe, heading, copy, header, source,
                            text -> text.replaceFirst(" (call[0-9]+) = bind\\(\"", " $1 = bind(\"unexpected_"));
                    case WEB -> rejectChange(recipe, heading, copy, header, source, text -> text.replaceFirst("script = \"", "script = \"void 0; "));
                }
            }
            return null;
        });
    }

    private static void extractJavaSources(ZipFile zip, Path copy) throws IOException {
        for (var entries = zip.entries(); entries.hasMoreElements();) {
            var entry = entries.nextElement();
            if (entry.isDirectory() || !entry.getName().startsWith("java/")) continue;
            var target = copy.resolve(entry.getName()).normalize();
            if (!target.startsWith(copy.resolve("java"))) throw new IllegalArgumentException("Invalid Java source path " + entry.getName());
            Files.createDirectories(target.getParent());
            try (var in = zip.getInputStream(entry)) { Files.copy(in, target); }
        }
    }

    private static void verifyArchive(ZipFile zip, Path root, String prefix) throws IOException {
        try (var files = Files.walk(root)) {
            for (var file : files.filter(Files::isRegularFile).toList()) {
                String path = prefix + root.relativize(file).toString().replace(File.separatorChar, '/');
                var entry = zip.getEntry(path);
                if (entry != null) {
                    try (var in = zip.getInputStream(entry)) { if (Arrays.equals(in.readAllBytes(), Files.readAllBytes(file))) continue; }
                }
                throw new IllegalStateException("Published binding differs: " + zip.getName() + "!/" + path);
            }
        }
    }

    private static void rejectChange(Recipe recipe, String heading, Path root, Path header, Path file,
                                     UnaryOperator<String> mutate) throws IOException {
        String original = Files.readString(file);
        String changed = mutate.apply(original);
        if (changed.equals(original)) throw new IllegalStateException("Missing " + heading + " mutation point in " + file);
        Files.writeString(file, changed);
        try {
            BindingVerifier.verify(recipe, heading, root, header);
            throw new IllegalStateException("An inconsistent " + heading + " binding was accepted in " + file);
        } catch (IllegalArgumentException detected) {
            if (!String.valueOf(detected.getMessage()).contains("[" + heading + "]")) throw detected;
        } finally { Files.writeString(file, original); }
    }
}
