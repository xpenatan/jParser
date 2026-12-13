package com.github.xpenatan.jparser.builder.cmake;

import com.github.xpenatan.jparser.builder.sdk.NativeSdk;
import java.io.File;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public final class CMakeImports {
    private CMakeImports() {}

    public static String path(File file) {
        return file.getAbsolutePath().replace('\\', '/').replace("\"", "\\\"").replace(";", "\\;");
    }

    public static String render(List<NativeSdk> sdks, File installedRoot) {
        var cmake = new StringBuilder();
        for (var sdk : sdks) {
            File root = installedRoot == null ? sdk.root() : new File(installedRoot, sdk.name());
            String target = "jp_sdk_" + sdk.name();
            cmake.append("add_library(%s %s IMPORTED)\n".formatted(target, sdk.linkage().toUpperCase(Locale.ROOT)));
            cmake.append("set_target_properties(%s PROPERTIES IMPORTED_LOCATION \"%s\" INTERFACE_INCLUDE_DIRECTORIES \"%s\")\n"
                    .formatted(target, path(new File(root, sdk.location())), path(new File(root, "include"))));
            if (sdk.importLibrary() != null) {
                cmake.append("set_target_properties(%s PROPERTIES IMPORTED_IMPLIB \"%s\")\n"
                        .formatted(target, path(new File(root, sdk.importLibrary()))));
            }
            File[] files = new File(sdk.root(), "implementation").listFiles();
            if (files == null) continue;
            Arrays.sort(files, Comparator.comparing(File::getName));
            for (File file : files) {
                cmake.append("target_link_libraries(%s INTERFACE \"%s\")\n"
                        .formatted(target, path(new File(root, "implementation/" + file.getName()))));
            }
        }
        return cmake.toString();
    }
}
