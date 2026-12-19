package com.github.xpenatan.jparser.builder.game;

import com.github.xpenatan.jparser.builder.NativeVariant;
import com.github.xpenatan.jparser.builder.io.BuildFiles;
import com.github.xpenatan.jparser.builder.tool.LibraryInputs;
import com.github.xpenatan.jparser.builder.cmake.GameCMakeHook;
import com.github.xpenatan.jparser.builder.sdk.NativeSdk;
import com.github.xpenatan.jparser.builder.sdk.NativeSdkArchives;
import com.github.xpenatan.jparser.generator.BindingVerifier;
import com.github.xpenatan.jparser.model.RecipeIO;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

final class GameSdk {
    private GameSdk() {}

    static File prepare(Collection<? extends File> apiClasspath, String platform, NativeVariant variant, Collection<? extends File> archives, File generated,
                        File installed, Map<String, String> libraryLinkage, Map<String, String> requiredFeatures) {
        return BuildFiles.publish(installed, stage -> {
            var runtime = Files.createDirectories(stage.toPath().resolve("runtime"));
            var sdks = NativeSdkArchives.unpack(archives, new File(stage, "sdk"), variant.getLinkage(), libraryLinkage, platform);
            var api = LibraryInputs.discover(apiClasspath);
            var byName = new LinkedHashMap<String, NativeSdk>();
            for (var sdk : sdks) byName.put(sdk.name(), sdk);
            NativeSdk.validateToolchains(sdks, requiredFeatures);
            if (!byName.keySet().equals(api.keySet())) throw new IllegalArgumentException("SDK/API mismatch: " + byName.keySet() + " versus " + api.keySet());
            var generators = new LinkedHashSet<String>();
            for (var sdk : sdks) {
                generators.add(sdk.generator());
                if (!variant.getConfiguration().isEmpty() && !sdk.configuration().equals(variant.getConfiguration())) {
                    throw new IllegalArgumentException("Incompatible " + sdk.name() + " SDK: expected " + variant.getConfiguration() + " but got " + sdk.configuration());
                }
                if (!sdk.abi().equals(api.get(sdk.name()).getProperty("abi"))) {
                    throw new IllegalArgumentException("SDK ABI mismatch for " + sdk.name() + "/" + sdk.linkage());
                }
                var model = RecipeIO.read(generated.toPath().resolve("resolved/" + sdk.name() + ".json"));
                for (var dep : model.dependencies()) {
                    String required = dep.linkage().equals("any") && sdk.linkage().equals("shared") ? "shared" : dep.linkage();
                    var dependency = byName.get(dep.library());
                    String actual = dependency == null ? null : dependency.linkage();
                    if (!required.equals("any") && !required.equals(actual)) {
                        throw new IllegalArgumentException(sdk.name() + " requires " + dep.library() + " " + required + "; selected " + actual);
                    }
                }
                BindingVerifier.verify(model, "JNATIVE", generated.toPath(), sdk.root().toPath().resolve("include/" + model.abiHeader()));
                if (sdk.linkage().equals("shared")) {
                    stageRuntime(sdk.root().toPath().resolve(sdk.location()), runtime);
                    var extra = new File(sdk.root(), "runtime").listFiles();
                    if (extra != null) for (var file : extra) stageRuntime(file.toPath(), runtime);
                }
            }
            if (generators.size() > 1) throw new IllegalArgumentException("Incompatible SDK toolchains " + generators);
            Files.writeString(stage.toPath().resolve("platform.txt"), platform);
            Files.writeString(stage.toPath().resolve("generator.txt"), generators.stream().findFirst().orElse(""));
            var dependencies = new HashMap<String, List<String>>();
            api.forEach((key, marker) -> dependencies.put(key, Arrays.stream(marker.getProperty("dependencies", "").split(","))
                    .filter(name -> !name.isEmpty()).toList()));
            GameCMakeHook.write(sdks, dependencies, stage, installed);
        });
    }

    private static void stageRuntime(Path file, Path directory) throws IOException {
        Path target = directory.resolve(file.getFileName());
        if (!Files.exists(target)) Files.copy(file, target);
        else if (Files.mismatch(file, target) >= 0) throw new IllegalArgumentException("Conflicting runtime files named " + file.getFileName());
    }
}
