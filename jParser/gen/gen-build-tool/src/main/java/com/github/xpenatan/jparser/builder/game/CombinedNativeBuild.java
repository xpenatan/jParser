package com.github.xpenatan.jparser.builder.game;

import com.github.xpenatan.jparser.builder.ArchiveInput;
import com.github.xpenatan.jparser.builder.Builder;
import com.github.xpenatan.jparser.builder.LibraryArchive;
import com.github.xpenatan.jparser.builder.LibraryArtifacts;
import com.github.xpenatan.jparser.builder.cmake.CMakeImports;
import com.github.xpenatan.jparser.builder.cmake.CMakeProject;
import com.github.xpenatan.jparser.builder.io.BuildFiles;
import com.github.xpenatan.jparser.builder.io.BuildProcess;
import com.github.xpenatan.jparser.builder.sdk.NativeSdk;
import com.github.xpenatan.jparser.builder.sdk.NativeSdkArchives;
import com.github.xpenatan.jparser.builder.tool.LibraryBackend;
import com.github.xpenatan.jparser.model.Recipe;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/** Final link of the native SDKs selected by a game. */
final class CombinedNativeBuild {
    private static final Pattern JNI_SYMBOL = Pattern.compile("JNICALL\\s+(Java_\\w+)\\s*\\(");

    static void requireDesktopBackend(LibraryBackend backend) {
        if (backend != LibraryBackend.JNI && backend != LibraryBackend.FFM) {
            throw new IllegalArgumentException("Combined native linking requires JNI or FFM, received " + backend);
        }
    }

    static File generate(String name, LibraryBackend backend, List<Recipe> recipes,
                         Collection<? extends File> archives, File destination, GameBuilder.CombinedOptions settings) {
        if (!name.matches("[A-Za-z_][A-Za-z_0-9]*")) throw new IllegalArgumentException("Invalid native output name: " + name);
        if (recipes.isEmpty()) throw new IllegalArgumentException("No native libraries on the game API classpath");
        String platform = Builder.hostPlatform();
        return BuildFiles.publish(destination, true, stage -> {
            var sdks = NativeSdkArchives.unpack(archives, new File(stage, "sdk"), "static", Map.of(), platform);
            NativeSdk.validateToolchains(sdks, Map.of());
            var members = new TreeMap<String, NativeSdk>();
            for (var sdk : sdks) members.put(sdk.name(), sdk);
            var ids = recipes.stream().map(Recipe::library).toList();
            if (!members.keySet().equals(Set.copyOf(ids))) {
                throw new IllegalArgumentException("Expected static SDKs for " + ids + " on " + platform + ", received " + members.keySet());
            }
            String inputConfiguration = sdks.get(0).configuration();
            String config = settings.cache().getOrDefault("CMAKE_BUILD_TYPE", "");
            var abiOptions = new HashSet<List<String>>();
            var symbols = new LinkedHashSet<String>();
            var linkOptions = new LinkedHashSet<String>();
            var bridges = new ArrayList<String>();
            var bridgeSettings = new StringBuilder();
            Path runtime = stage.toPath().resolve("runtime");
            String resourcePath = LibraryArtifacts.NATIVE_RESOURCES + "/" + platform;
            Path resources = Files.createDirectories(runtime.resolve(resourcePath));
            for (var recipe : recipes) {
                for (var dependency : recipe.dependencies()) {
                    if (dependency.linkage().equals("shared")) {
                        throw new IllegalArgumentException(recipe.library() + " requires shared " + dependency.library()
                                + "; a combined runtime requires static link inputs");
                    }
                }
                var sdk = members.get(recipe.library());
                if (!sdk.abi().equals(recipe.abiFingerprint()) || !inputConfiguration.equals(sdk.configuration())) {
                    throw new IllegalArgumentException("Incompatible ABI or configuration for " + sdk.name());
                }
                Path root = sdk.root().toPath();
                if (!Files.isRegularFile(root.resolve("abi-options.txt"))) {
                    throw new IllegalArgumentException("Rebuild the static SDK for combined linking: " + sdk.name());
                }
                abiOptions.add(Files.readAllLines(root.resolve("abi-options.txt")));
                linkOptions.addAll(Files.readAllLines(root.resolve("link-options.txt")));
                for (String line : Files.readAllLines(root.resolve("exports.def"))) {
                    String symbol = line.trim();
                    if (!symbol.isEmpty() && !symbol.equals("EXPORTS")) addSymbol(symbols, symbol);
                }
                String binary = System.mapLibraryName(name);
                Files.writeString(resources.resolve(sdk.name() + ".provider"), binary);
                Path metadata = Files.createDirectories(runtime.resolve("META-INF/jparser/runtime"));
                Files.writeString(metadata.resolve(sdk.name() + ".properties"), "name=" + sdk.name() + "\nabi=" + sdk.abi()
                        + "\nplatform=" + platform + "\nprovider=" + binary + "\n");
                if (backend == LibraryBackend.JNI) {
                    String bridge = "sdk/" + sdk.name() + "/bridge/" + sdk.name() + "_jni.cpp";
                    Path source = stage.toPath().resolve(bridge);
                    if (!Files.isRegularFile(source)) throw new IllegalArgumentException("Missing JNI bridge for " + sdk.name());
                    var methods = JNI_SYMBOL.matcher(Files.readString(source));
                    while (methods.find()) addSymbol(symbols, methods.group(1));
                    bridges.add(bridge);
                    appendBridgeSettings(bridgeSettings, bridge, root.resolve("bridge/cpp-options.txt"));
                }
            }
            if (abiOptions.size() != 1) throw new IllegalArgumentException("Incompatible memory or threading options: " + abiOptions);
            Files.writeString(stage.toPath().resolve("bundle.def"), "EXPORTS\n    " + String.join("\n    ", symbols) + "\n");
            var installed = new File(destination, "sdk");
            var imports = CMakeImports.render(sdks, installed).replace(CMakeImports.path(installed) + "/", "${CMAKE_CURRENT_LIST_DIR}/sdk/");
            Files.writeString(stage.toPath().resolve("imports.cmake"), imports + bridgeSettings);
            Files.writeString(stage.toPath().resolve("entry.cpp"), "// The public entry points are supplied by the selected static SDKs.\n");
            Files.writeString(stage.toPath().resolve("CMakeLists.txt"),
                    cmake(name, sdks.get(0), ids, bridges, symbols, linkOptions, resourcePath, settings));
            Files.writeString(stage.toPath().resolve("combined.properties"), "backend=" + backend + "\nconfiguration=" + config + "\n");
            var cache = new TreeMap<>(settings.cache());
            CMakeProject.writePresets(stage, config, name, cache.remove("CMAKE_GENERATOR"), cache);
        });
    }

    private static void appendBridgeSettings(StringBuilder script, String source, Path file) throws IOException {
        for (String value : Files.readAllLines(file)) {
            script.append("set_property(SOURCE ").append(source).append(" APPEND PROPERTY COMPILE_OPTIONS")
                    .append(' ').append(CMakeProject.literal(value.replace(";", "\\;"))).append(")\n");
        }
    }

    private static void addSymbol(Set<String> symbols, String symbol) {
        if (!symbol.matches("[A-Za-z_][A-Za-z_0-9]*")) throw new IllegalArgumentException("Invalid export: " + symbol);
        if (!symbols.add(symbol)) throw new IllegalArgumentException("Conflicting native export: " + symbol);
    }

    private static String cmake(String name, NativeSdk toolchain, List<String> ids, List<String> bridges,
                                Set<String> symbols, Set<String> options, String resourcePath, GameBuilder.CombinedOptions settings) {
        var script = new StringBuilder();
        new TreeMap<>(settings.cache()).forEach((key, value) -> {
            if (!key.equals("CMAKE_GENERATOR")) script.append(CMakeProject.cacheEntry(key, value));
        });
        script.append(settings.cmakeLists() == null ? "project(jparser_combined)" : settings.cmakeLists())
                .append("\ninclude(imports.cmake)\n");
        script.append("if(NOT CMAKE_CXX_COMPILER_ID STREQUAL ").append(CMakeProject.literal(toolchain.compiler()))
                .append(" OR NOT CMAKE_CXX_COMPILER_VERSION MATCHES ").append(CMakeProject.literal("^" + toolchain.compilerMajor() + "([.]|$)"))
                .append(")\n    message(FATAL_ERROR \"Compiler incompatible with selected jParser static SDKs\")\nendif()\n");
        script.append("""
                add_library(bundle entry.cpp)
                get_target_property(bundle_type bundle TYPE)
                if(NOT bundle_type STREQUAL "SHARED_LIBRARY")
                    message(FATAL_ERROR "A loadable JNI or FFM bundle requires BUILD_SHARED_LIBS=ON")
                endif()
                """);
        if (settings.useDefFile()) script.append("target_sources(bundle PRIVATE bundle.def)\n");
        if (!settings.symbolOption().isEmpty()) {
            for (String symbol : symbols) {
                String option = settings.symbolOption().replace("@SYMBOL@", symbol);
                script.append("target_link_options(bundle PRIVATE ").append(CMakeProject.literal(option)).append(")\n");
            }
        }
        if (!bridges.isEmpty()) {
            script.append("find_package(JNI REQUIRED)\ntarget_include_directories(bundle PRIVATE ${JNI_INCLUDE_DIRS})\n");
            for (String bridge : bridges) script.append("target_sources(bundle PRIVATE ").append(bridge).append(")\n");
        }
        script.append("set_target_properties(bundle PROPERTIES OUTPUT_NAME ").append(name).append(")\n");
        var linkOrder = new ArrayList<>(ids);
        Collections.reverse(linkOrder);
        for (String id : linkOrder) {
            String library = "jp_sdk_" + id;
            if (!settings.libraryExpression().isEmpty()) library = settings.libraryExpression().replace("@LIBRARY@", library);
            script.append("target_link_libraries(bundle PRIVATE ").append(CMakeProject.literal(library)).append(")\n");
        }
        for (String option : options) script.append("target_link_options(bundle PRIVATE ").append(CMakeProject.literal(option)).append(")\n");
        script.append("install(DIRECTORY runtime/ DESTINATION .)\ninstall(FILES \"$<TARGET_FILE:bundle>\" DESTINATION ").append(resourcePath).append(")\n");
        return script.toString();
    }

    static File build(File project, File work, File jar) {
        BuildFiles.protectInputs(work, List.of(project));
        BuildFiles.protectInputs(jar, List.of(project, work));
        return BuildFiles.exclusive(new File(work, ".combined.lock"), () -> {
            var props = new Properties();
            try (var in = Files.newInputStream(project.toPath().resolve("combined.properties"))) { props.load(in); }
            requireDesktopBackend(LibraryBackend.valueOf(props.getProperty("backend")));
            String config = props.getProperty("configuration");
            String objects = new File(work, "objects").getAbsolutePath();
            BuildProcess.run(List.of("cmake", "-S", project.getAbsolutePath(), "-B", objects, "--preset", "library"), Map.of());
            BuildProcess.run(CMakeProject.command("--build", objects, config), Map.of());
            return BuildFiles.temporary(stage -> {
                BuildProcess.run(CMakeProject.command("--install", objects, config, "--prefix", stage.getAbsolutePath()), Map.of());
                return new LibraryArchive(List.of(new ArchiveInput(stage))).write(jar);
            });
        });
    }

    private CombinedNativeBuild() {}
}
