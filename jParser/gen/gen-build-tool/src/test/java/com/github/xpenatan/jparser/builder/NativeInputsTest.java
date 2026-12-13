package com.github.xpenatan.jparser.builder;

import com.github.xpenatan.jparser.builder.tool.LibraryInputs;
import com.github.xpenatan.jparser.builder.sdk.NativeSdk;
import com.github.xpenatan.jparser.builder.sdk.NativeSdkArchives;
import com.github.xpenatan.jparser.model.Recipe;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import static org.junit.jupiter.api.Assertions.*;

class NativeInputsTest {
    @TempDir
    File temporary;

    private Recipe library(String name, Recipe.Dependency... dependencies) {
        return new Recipe(1, name, "sample." + name, "Api", 1, name + "/abi.h", List.of(), List.of(dependencies), "finger-" + name, "", false);
    }

    private Recipe.Dependency requires(String name, String abi) {
        return new Recipe.Dependency(name, "sample:" + name + "-api:1", abi, "any");
    }

    private Map<String, Recipe> models(Recipe... recipes) {
        var models = new LinkedHashMap<String, Recipe>();
        for (var recipe : recipes) models.put(recipe.library(), recipe);
        return models;
    }

    @Test
    void oneCorePrecedesBothExtensions() {
        var a = library("a");
        var b = library("b", requires("a", "1"));
        var c = library("c", requires("a", "1"));
        assertEquals(List.of("a", "c", "b"), LibraryInputs.ordered(models(c, b, a)).stream().map(Recipe::library).toList());
        rejectGraph("missing native library a", b);
        rejectGraph("cycle", library("a", requires("b", "1")), b);
        rejectGraph("ABI 2", a, library("b", requires("a", "2")));
    }

    private void rejectGraph(String reason, Recipe... recipes) {
        var error = assertThrows(IllegalArgumentException.class, () -> LibraryInputs.ordered(models(recipes)));
        assertTrue(error.getMessage().contains(reason), error.getMessage());
    }

    private File archive(String platform, String linkage, boolean includeBinary, String binary) throws IOException {
        var file = new File(temporary, "sdk.jar");
        try (var zip = new ZipOutputStream(new FileOutputStream(file))) {
            zip.putNextEntry(new ZipEntry("sdk.properties"));
            zip.write(("name=counter\nabi=fingerprint\nplatform=" + platform + "\nlinkage=" + linkage + "\nlocation=" + binary + "\nimplib=\n")
                    .getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            if (includeBinary) {
                zip.putNextEntry(new ZipEntry(binary));
                zip.write(42);
                zip.closeEntry();
            }
        }
        return file;
    }

    @Test
    void nativeSelectionRejectsWrongPlatformLinkageMissingFilesAndTraversal() throws IOException {
        String platform = Builder.hostPlatform();
        for (var variant : List.of(List.of("other", "shared"), List.of(platform, "static"))) {
            var jar = archive(variant.get(0), variant.get(1), true, "bin/counter.dll");
            assertTrue(assertThrows(IllegalArgumentException.class, () -> NativeSdkArchives.unpack(List.of(jar), temporary, "shared"))
                    .getMessage().contains("counter"));
        }
        var missing = archive(platform, "shared", false, "bin/counter.dll");
        assertTrue(assertThrows(IOException.class, () -> NativeSdkArchives.unpack(List.of(missing), temporary, "shared")).getMessage().contains("counter"));
        var escaping = archive(platform, "shared", true, "../outside");
        assertTrue(assertThrows(IOException.class, () -> NativeSdkArchives.unpack(List.of(escaping), temporary, "shared")).getMessage().contains("Invalid SDK path"));
        assertFalse(new File(temporary, "outside").exists());
    }

    private NativeSdk sdk(String name, String compiler, String version, String crt) {
        return new NativeSdk(name, temporary, "finger", "static", "a.lib", null, "Visual Studio", "Release",
                compiler, version, crt, Map.of("feature.backend", "Dawn"));
    }

    @Test
    void checksCompilerMajorRuntimeAndRequiredFeatures() {
        var a = sdk("a", "MSVC", "19.51", "MultiThreadedDLL");
        var b = sdk("b", "MSVC", "19.50", "MultiThreadedDLL");
        NativeSdk.validateToolchains(List.of(a, b), Map.of("a.backend", "Dawn"));
        for (var wrong : List.of(sdk("b", "MSVC", "18.1", "MultiThreadedDLL"), sdk("b", "MSVC", "19.50", "MultiThreadedDebugDLL"),
                sdk("b", "Clang", "19.50", "MultiThreadedDLL"))) {
            assertTrue(assertThrows(IllegalArgumentException.class, () -> NativeSdk.validateToolchains(List.of(a, wrong), Map.of())).getMessage().contains("b"));
        }
        assertTrue(assertThrows(IllegalArgumentException.class, () -> NativeSdk.validateToolchains(List.of(a, b), Map.of("a.backend", "wgpu")))
                .getMessage().contains("a.backend"));
    }
}
