package com.github.xpenatan.jparser.builder.sdk;

import com.github.xpenatan.jparser.model.Recipe;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public final class NativeSdkPackage {
    private final Recipe model;
    private final String platform;
    private final String mode;
    private final String config;
    private final Map<String, String> features;

    public NativeSdkPackage(Recipe model, String platform, String mode, String config, Map<String, String> features) {
        this.model = model;
        this.platform = platform;
        this.mode = mode;
        this.config = config;
        this.features = features;
    }

    public void assemble(File stage, File obj) throws IOException {
        boolean windows = platform.startsWith("windows");
        String id = model.library();
        String archive = windows ? id + ".lib" : "lib" + id + ".a";
        String location = mode.equals("static") ? "lib/" + archive : (windows ? "bin/" : "lib/") + System.mapLibraryName(id);
        String implib = mode.equals("shared") && windows ? "lib/" + archive : "";
        String generator;
        try (var lines = Files.lines(obj.toPath().resolve("CMakeCache.txt"))) {
            String prefix = "CMAKE_GENERATOR:INTERNAL=";
            generator = lines.filter(line -> line.startsWith(prefix)).findFirst().orElseThrow().substring(prefix.length());
        }
        var metadata = new StringBuilder("name=%s\nabi=%s\nplatform=%s\nlinkage=%s\nlocation=%s\nimplib=%s\n".formatted(
                id, model.abiFingerprint(), platform, mode, location, implib));
        metadata.append("format=2\n");
        metadata.append("generator=%s\nconfiguration=%s\n".formatted(generator, config));
        metadata.append(Files.readString(obj.toPath().resolve("jparser-" + config + ".properties")));
        features.forEach((key, value) -> metadata.append("feature.").append(key).append('=').append(value).append('\n'));
        Files.writeString(stage.toPath().resolve("sdk.properties"), metadata);
        if (!new File(stage, location).isFile()) throw new IllegalStateException("Missing native artifact " + location);
        if (mode.equals("shared")) stageRuntime(stage.toPath(), id, location);
    }

    private void stageRuntime(Path stage, String id, String location) throws IOException {
        var folder = Files.createDirectories(stage.resolve("META-INF/jparser/native/" + platform));
        Files.copy(stage.resolve(location), folder.resolve(System.mapLibraryName(id)));
        Files.writeString(folder.resolve(id + ".provider"), System.mapLibraryName(id));
        File[] extra = stage.resolve("runtime").toFile().listFiles();
        if (extra == null || extra.length == 0) return;
        Arrays.sort(extra, Comparator.comparing(File::getName));
        for (File file : extra) {
            var target = folder.resolve(file.getName());
            if (Files.exists(target)) throw new IllegalArgumentException("Duplicate native filename " + file.getName());
            Files.copy(file.toPath(), target);
        }
        Files.writeString(folder.resolve(id + ".payload"), Arrays.stream(extra).map(File::getName).collect(Collectors.joining("\n", "", "\n")));
    }
}
