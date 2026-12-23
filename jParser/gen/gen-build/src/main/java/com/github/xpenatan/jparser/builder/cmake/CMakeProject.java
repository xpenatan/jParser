package com.github.xpenatan.jparser.builder.cmake;

import com.google.gson.GsonBuilder;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Renders a standalone CMake source tree with the same configuration used by the native build. */
public final class CMakeProject {
    private CMakeProject() {}

    public static List<String> command(String action, String objects, String configuration, String... options) {
        var command = new ArrayList<>(List.of("cmake", action, objects));
        if (!configuration.isEmpty()) command.addAll(List.of("--config", configuration));
        command.addAll(List.of(options));
        return command;
    }

    public static String literal(String value) {
        String delimiter = "=";
        while (value.contains("]" + delimiter + "]")) delimiter += "=";
        return "[" + delimiter + "[" + value + "]" + delimiter + "]";
    }

    public static String cacheEntry(String name, String value) {
        return "set(" + name + " " + literal(value) + " CACHE STRING \"Configured by the library\")\n";
    }

    public static void write(File directory, Map<String, String> settings, String options,
                             String configuration, String variant, String generator, Map<String, String> cache, String declarations) throws IOException {
        if ("ON".equals(settings.get("JP_WEB_MAIN"))) {
            for (String file : List.of("web-heap.cpp", "web-pie.cmake", "web-pie.js")) {
                String resource = file.endsWith(".js") ? "loader/web/" + file : file;
                try (var source = CMakeProject.class.getResourceAsStream("/com/github/xpenatan/jparser/" + resource)) {
                    if (source == null) throw new IOException("Missing " + resource);
                    Files.copy(source, directory.toPath().resolve(file));
                }
            }
        }
        var preamble = new StringBuilder();
        settings.forEach((name, value) -> preamble.append("set(").append(name).append(' ').append(literal(value)).append(")\n"));
        cache.forEach((name, value) -> preamble.append(cacheEntry(name, value)));
        preamble.append(declarations).append('\n');
        try (var resource = CMakeProject.class.getResourceAsStream("/com/github/xpenatan/jparser/native-project.cmake")) {
            if (resource == null) throw new IllegalStateException("Missing native-project.cmake");
            String template = new String(resource.readAllBytes(), StandardCharsets.UTF_8);
            Files.writeString(directory.toPath().resolve("CMakeLists.txt"), template
                    .replace("# @BUILDER_OPTIONS@", options).replace("# @BUILDER_SETTINGS@", preamble.toString()));
        }
        writePresets(directory, configuration, variant, generator, cache);
    }

    public static void writePresets(File directory, String configuration, String variant, String generator) throws IOException {
        writePresets(directory, configuration, variant, generator, Map.of());
    }

    public static void writePresets(File directory, String configuration, String variant, String generator,
                                     Map<String, String> cache) throws IOException {
        var configure = new LinkedHashMap<String, Object>();
        configure.put("name", "library");
        configure.put("binaryDir", "${sourceDir}/../" + variant + "_objects");
        if (generator != null) configure.put("generator", generator);
        if (!cache.isEmpty()) configure.put("cacheVariables", cache);
        var build = new LinkedHashMap<String, String>();
        build.put("name", "library");
        build.put("configurePreset", "library");
        if (!configuration.isEmpty()) build.put("configuration", configuration);
        var presets = new LinkedHashMap<String, Object>();
        presets.put("version", 3);
        presets.put("configurePresets", List.of(configure));
        presets.put("buildPresets", List.of(build));
        var json = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
        Files.writeString(directory.toPath().resolve("CMakePresets.json"), json.toJson(presets) + "\n");
    }
}
