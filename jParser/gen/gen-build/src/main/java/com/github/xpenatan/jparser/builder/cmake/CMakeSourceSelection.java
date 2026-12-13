package com.github.xpenatan.jparser.builder.cmake;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Passes source roots and root-relative glob rules to the generated CMake project. */
public final class CMakeSourceSelection {
    private CMakeSourceSelection() {}

    public static void write(Path file, List<File> roots, List<String> includes, List<String> excludes) throws IOException {
        var paths = new ArrayList<String>();
        for (File root : roots) {
            if (!root.isDirectory()) throw new IllegalArgumentException("Native source directory does not exist: " + root);
            paths.add(root.toPath().toRealPath().toString().replace(File.separatorChar, '/'));
        }
        var script = new StringBuilder();
        writeList(script, "jp_source_roots", paths.stream().distinct().toList());
        writeList(script, "jp_include_patterns", includes.stream().map(CMakeSourceSelection::regex).toList());
        writeList(script, "jp_exclude_patterns", excludes.stream().map(CMakeSourceSelection::regex).toList());
        Files.writeString(file, script);
    }

    private static void writeList(StringBuilder script, String name, List<String> items) {
        script.append("set(").append(name);
        for (String item : items) {
            // CMake bracket arguments preserve spaces, regex escapes and literal dollar signs.
            script.append("\n  ").append(CMakeProject.literal(item.replace(";", "\\;")));
        }
        script.append(")\n");
    }

    private static String regex(String pattern) {
        String glob = pattern.replace('\\', '/');
        if (glob.isBlank() || glob.startsWith("/") || glob.matches("^[A-Za-z]:.*")) {
            throw new IllegalArgumentException("Expected a glob relative to a native source root: " + pattern);
        }
        var result = new StringBuilder("^");
        for (int i = 0; i < glob.length(); i++) {
            char c = glob.charAt(i);
            if (glob.startsWith("**/", i)) {
                result.append("(.*/)?");
                i += 2;
            } else if (glob.startsWith("**", i)) {
                result.append(".*");
                i++;
            } else if (c == '*') {
                result.append("[^/]*");
            } else if (c == '?') {
                result.append("[^/]");
            } else {
                if (".^$[]()|+".indexOf(c) >= 0) result.append('\\');
                result.append(c);
            }
        }
        return result.append('$').toString();
    }
}
