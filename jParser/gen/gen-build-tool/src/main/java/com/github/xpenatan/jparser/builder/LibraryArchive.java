package com.github.xpenatan.jparser.builder;

import com.github.xpenatan.jparser.builder.io.BuildFiles;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.TreeMap;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.jar.JarFile;

public final class LibraryArchive {
    private final List<ArchiveInput> inputs;
    private final Map<String, String> manifestAttributes;

    public LibraryArchive(List<ArchiveInput> inputs) { this(inputs, Map.of()); }

    LibraryArchive(List<ArchiveInput> inputs, Map<String, String> manifestAttributes) {
        this.inputs = List.copyOf(inputs);
        this.manifestAttributes = Map.copyOf(manifestAttributes);
    }

    public List<ArchiveInput> getInputs() { return inputs; }
    public Map<String, String> getManifestAttributes() { return manifestAttributes; }

    static final String CLASSIFIER = "JParser-Classifier";

    LibraryArchive classified(String artifact, String classifier) {
        var manifest = new TreeMap<>(manifestAttributes);
        manifest.put(CLASSIFIER, artifact + ":" + classifier);
        return new LibraryArchive(inputs, manifest);
    }

    /** Accept identical overlay headers, and reject ambiguous contents in either publication path. */
    public static boolean includeEntry(Map<String, File> files, String path, File file) {
        File previous = files.putIfAbsent(path, file);
        if (previous == null) return true;
        if (BuildFiles.io(() -> Files.mismatch(previous.toPath(), file.toPath())) != -1L)
            throw new IllegalArgumentException("Conflicting archive entry " + path);
        return false;
    }

    public File write(File destination) {
        return BuildFiles.io(() -> writeJar(destination.toPath().toAbsolutePath()));
    }

    private File writeJar(Path target) throws IOException {
        Files.createDirectories(target.getParent());
        var entries = new TreeMap<String, File>();
        var directories = new TreeSet<String>();
        for (var input : inputs) {
            if (!input.prefix().isEmpty()) directories.add(input.prefix() + "/");
            var root = input.source().toPath();
            if (!Files.exists(root)) throw new IllegalArgumentException("Missing archive input " + root);
            try (var tree = Files.walk(root)) {
                for (var file : tree.filter(Files::isRegularFile).toList()) {
                    String name = input.fileName();
                    if (name == null) name = Files.isDirectory(root) ? root.relativize(file).toString().replace(File.separatorChar, '/') : file.getFileName().toString();
                    String path = input.prefix().isEmpty() ? name : input.prefix() + "/" + name;
                    includeEntry(entries, path, file.toFile());
                }
            }
        }
        var scratch = Files.createTempFile(target.getParent(), ".jparser-", ".jar");
        try {
            try (var jar = new JarOutputStream(new BufferedOutputStream(Files.newOutputStream(scratch)))) {
                if (!manifestAttributes.isEmpty()) {
                    var manifest = new Manifest();
                    var attributes = manifest.getMainAttributes();
                    attributes.putValue("Manifest-Version", "1.0");
                    new TreeMap<>(manifestAttributes).forEach(attributes::putValue);
                    var entry = new JarEntry(JarFile.MANIFEST_NAME);
                    entry.setTime(0);
                    jar.putNextEntry(entry);
                    manifest.write(jar);
                    jar.closeEntry();
                }
                // ClassLoader.getResources can discover a directory only when it has its own ZIP entry.
                for (String path : directories) {
                    var entry = new JarEntry(path);
                    entry.setTime(0);
                    jar.putNextEntry(entry);
                    jar.closeEntry();
                }
                for (var item : entries.entrySet()) {
                    var entry = new JarEntry(item.getKey());
                    entry.setTime(0);
                    jar.putNextEntry(entry);
                    Files.copy(item.getValue().toPath(), jar);
                    jar.closeEntry();
                }
            }
            Files.move(scratch, target, StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(scratch); }
        return target.toFile();
    }
}
