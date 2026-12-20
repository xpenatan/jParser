package com.github.xpenatan.jparser.builder.cmake;

import com.github.xpenatan.jparser.builder.sdk.NativeSdk;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import static com.github.xpenatan.jparser.builder.cmake.CMakeImports.path;

public final class GameCMakeHook {
    private GameCMakeHook() {}

    public static void write(List<NativeSdk> sdks, Map<String, List<String>> dependencies, File stage, File installed) throws IOException {
        var root = new File(installed, "sdk");
        var prerequisites = new HashSet<String>();
        dependencies.values().forEach(prerequisites::addAll);
        var roots = sdks.stream().filter(sdk -> !prerequisites.contains(sdk.name())).toList();
        var hook = new StringBuilder("function(jp_attach_native_libraries)\n");
        hook.append(CMakeImports.render(sdks, root));
        for (var sdk : sdks) {
            var options = sdk.root().toPath().resolve("link-options.txt");
            if (sdk.linkage().equals("static") && Files.isRegularFile(options)) {
                for (String option : Files.readAllLines(options)) {
                    hook.append("target_link_options(jp_sdk_%s INTERFACE %s)\n".formatted(sdk.name(), CMakeProject.literal(option)));
                }
            }
            for (String dependency : dependencies.get(sdk.name())) {
                hook.append("target_link_libraries(jp_sdk_%s INTERFACE jp_sdk_%s)\n".formatted(sdk.name(), dependency));
            }
        }
        if (!roots.isEmpty()) {
            appendToolchainCheck(hook, sdks.get(0), stage, installed);
            appendGameTargets(hook, sdks, roots, root);
        }
        hook.append("endfunction()\ncmake_language(DEFER CALL jp_attach_native_libraries)\n");
        Files.writeString(stage.toPath().resolve("jparser.cmake"), hook);
    }

    private static void appendToolchainCheck(StringBuilder hook, NativeSdk sdk, File stage, File installed) throws IOException {
        String compiler = sdk.compiler();
        String major = sdk.compilerMajor();
        if (!compiler.matches("[A-Za-z0-9_]+") || !major.matches("[0-9]+")) {
            throw new IllegalArgumentException("Invalid compiler identity in " + sdk.name());
        }
        hook.append("if(NOT CMAKE_CXX_COMPILER_ID STREQUAL \"%s\" OR NOT CMAKE_CXX_COMPILER_VERSION MATCHES \"^%s([.]|$)\")\n".formatted(compiler, major));
        hook.append("message(FATAL_ERROR \"jParser SDKs require %s %s.x, game uses ${CMAKE_CXX_COMPILER_ID} ${CMAKE_CXX_COMPILER_VERSION}\")\nendif()\n".formatted(compiler, major));
        if (compiler.equals("MSVC") && !sdk.crt().equals("unspecified")) {
            String dll = sdk.crt().endsWith("DLL") ? "!" : "";
            String debug = sdk.crt().contains("Debug") ? "!" : "";
            Files.writeString(stage.toPath().resolve("check-crt.cpp"),
                    "#if %sdefined(_DLL) || %sdefined(_DEBUG)\n#error jParser SDKs require the %s C runtime\n#endif\n".formatted(dll, debug, sdk.crt()));
            hook.append("target_sources(jnative_app PRIVATE \"%s\")\n".formatted(path(new File(installed, "check-crt.cpp"))));
        }
    }

    private static void appendGameTargets(StringBuilder hook, List<NativeSdk> sdks, List<NativeSdk> roots, File installed) {
        hook.append("foreach(target IN ITEMS jnative_classes jnative_launcher jnative_app)\nif(TARGET ${target})\n");
        for (var sdk : sdks) {
            hook.append("target_include_directories(${target} PRIVATE \"%s\")\n".formatted(path(new File(installed, sdk.name() + "/include"))));
        }
        hook.append("endif()\nendforeach()\ntarget_link_libraries(jnative_app PRIVATE");
        for (var sdk : roots) hook.append(" jp_sdk_").append(sdk.name());
        hook.append(")\n");
        for (var sdk : sdks) {
            if (sdk.linkage().equals("shared")) {
                hook.append("add_custom_command(TARGET jnative_app POST_BUILD COMMAND \"${CMAKE_COMMAND}\" -E copy_if_different \"%s\" \"$<TARGET_FILE_DIR:jnative_app>\")\n"
                        .formatted(path(new File(installed, sdk.name() + "/" + sdk.location()))));
            }
        }
    }
}
