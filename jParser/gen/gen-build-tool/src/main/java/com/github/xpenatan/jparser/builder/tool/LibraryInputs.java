package com.github.xpenatan.jparser.builder.tool;

import com.github.xpenatan.jparser.builder.LibraryArtifacts;
import com.github.xpenatan.jparser.builder.io.BuildFiles;
import com.github.xpenatan.jparser.model.Recipe;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.ZipFile;

/** Reads API markers and orders native libraries after their prerequisites. */
public final class LibraryInputs {
    private LibraryInputs() {}

    public static Map<String, Properties> discover(Collection<? extends File> classpath) {
        return BuildFiles.io(() -> {
            var libraries = new TreeMap<String, Properties>();
            String prefix = LibraryArtifacts.MARKERS + "/";
            for (var file : classpath) {
                if (file.isDirectory()) {
                    var markers = new File(file, prefix).listFiles(f -> f.isFile() && f.getName().endsWith(".properties"));
                    if (markers != null) for (var marker : markers) register(libraries, new FileInputStream(marker), file);
                } else if (file.isFile() && file.getName().endsWith(".jar")) {
                    try (var zip = new ZipFile(file)) {
                        for (var entries = zip.entries(); entries.hasMoreElements();) {
                            var entry = entries.nextElement();
                            if (entry.getName().startsWith(prefix) && entry.getName().endsWith(".properties")) {
                                register(libraries, zip.getInputStream(entry), file);
                            }
                        }
                    }
                }
            }
            return libraries;
        });
    }

    private static void register(Map<String, Properties> libraries, InputStream stream, File file) throws IOException {
        var marker = new Properties();
        try (stream) { marker.load(stream); }
        String name = marker.getProperty("library");
        if (name == null) throw new IllegalArgumentException("Missing library identity in " + file);
        var previous = libraries.putIfAbsent(name, marker);
        if (previous != null && !previous.equals(marker)) throw new IllegalArgumentException("Conflicting API metadata for " + name + " in " + file);
    }

    public static List<Recipe> ordered(Map<String, Recipe> models) {
        var result = new ArrayList<Recipe>();
        var done = new HashSet<String>();
        var visiting = new LinkedHashSet<String>();
        for (Recipe model : models.values()) visit(model, models, visiting, done, result);
        return result;
    }

    private static void visit(Recipe model, Map<String, Recipe> models, Set<String> visiting, Set<String> done, List<Recipe> result) {
        String id = model.library();
        if (done.contains(id)) return;
        if (!visiting.add(id)) throw new IllegalArgumentException("Native library cycle " + String.join(" -> ", visiting) + " -> " + id);
        for (var dependency : model.dependencies()) {
            String path = String.join(" -> ", visiting) + " -> " + dependency.library();
            var prerequisite = models.get(dependency.library());
            if (prerequisite == null) throw new IllegalArgumentException(id + " needs missing native library " + dependency.library() + " on " + path);
            if (!dependency.abi().equals(prerequisite.abiFingerprint()) && !dependency.abi().equals(String.valueOf(prerequisite.abiMajor()))) {
                throw new IllegalArgumentException(id + " needs " + dependency.library() + " ABI " + dependency.abi() + ", got " + prerequisite.abiFingerprint() + " on " + path);
            }
            visit(prerequisite, models, visiting, done, result);
        }
        visiting.remove(id);
        done.add(id);
        result.add(model);
    }
}
