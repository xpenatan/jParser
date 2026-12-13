package com.github.xpenatan.jparser.builder.cmake;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import static com.github.xpenatan.jparser.builder.cmake.CMakeImports.path;

public final class PrebuiltLibrary {
    private PrebuiltLibrary() {}

    public static File writeProject(Map<String, String> record, String id, String mode, String config,
                                    File base, File directory, String target) throws IOException {
        var input = base.toPath().resolve(record.get("file")).toFile();
        var headers = base.toPath().resolve(record.get("include")).toFile();
        String kind = record.getOrDefault("kind", "static");
        if (!input.isFile() || !headers.isDirectory() || !Set.of("static", "shared").contains(kind)
                || !(mode.equals("shared") || kind.equals("static"))) {
            throw new IllegalArgumentException("Invalid prebuilt " + id + " " + mode + "/" + config + ": " + input + " and " + headers);
        }
        var cmake = new StringBuilder();
        cmake.append("add_library(%s %s IMPORTED GLOBAL)\n".formatted(target, kind.toUpperCase(Locale.ROOT)));
        cmake.append("set_target_properties(%s PROPERTIES IMPORTED_LOCATION \"%s\" INTERFACE_INCLUDE_DIRECTORIES \"%s\")\n"
                .formatted(target, path(input), path(headers)));
        if (record.containsKey("importLibrary")) {
            cmake.append("set_target_properties(%s PROPERTIES IMPORTED_IMPLIB \"%s\")\n"
                    .formatted(target, path(base.toPath().resolve(record.get("importLibrary")).toFile())));
        }
        cmake.append("install(DIRECTORY \"%s/\" DESTINATION include)\n".formatted(path(headers)));
        if (kind.equals("shared")) cmake.append("install(FILES \"%s\" DESTINATION runtime)\n".formatted(path(input)));
        Files.createDirectories(directory.toPath());
        Files.writeString(directory.toPath().resolve("CMakeLists.txt"), cmake);
        return directory;
    }
}
