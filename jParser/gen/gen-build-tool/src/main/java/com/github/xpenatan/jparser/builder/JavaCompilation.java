package com.github.xpenatan.jparser.builder;

import com.github.xpenatan.jparser.builder.io.BuildFiles;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;

public final class JavaCompilation {
    private JavaCompilation() {}

    public static File compile(Collection<? extends File> roots, Collection<? extends File> classpath, File destination, Integer release) {
        var inputs = new ArrayList<File>(roots);
        inputs.addAll(classpath);
        BuildFiles.protectInputs(destination, inputs);
        var compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) throw new IllegalStateException("Compiling Java bindings requires a JDK");
        return BuildFiles.publish(destination, classes -> {
            var sources = new ArrayList<Path>();
            for (var root : roots) {
                if (!root.exists()) continue;
                try (var tree = Files.walk(root.toPath())) {
                    sources.addAll(tree.filter(p -> p.toString().endsWith(".java") && Files.isRegularFile(p)).toList());
                }
            }
            if (sources.isEmpty()) throw new IllegalArgumentException("No Java sources in " + roots);
            try (var files = compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
                files.setLocation(StandardLocation.CLASS_OUTPUT, List.of(classes));
                files.setLocation(StandardLocation.CLASS_PATH, classpath);
                List<String> options = release == null ? List.of() : List.of("--release", Integer.toString(release));
                if (!compiler.getTask(null, files, null, options, null, files.getJavaFileObjectsFromPaths(sources)).call()) {
                    throw new IllegalStateException("Java compilation failed for " + roots);
                }
            }
        });
    }
}
