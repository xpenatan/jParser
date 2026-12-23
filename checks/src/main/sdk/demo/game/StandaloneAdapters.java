package demo.game;

import com.github.xpenatan.jparser.builder.Builder;
import com.github.xpenatan.jparser.builder.JavaCompilation;
import com.github.xpenatan.jparser.builder.LibraryArtifacts;
import com.github.xpenatan.jparser.builder.LibraryBindings;
import com.github.xpenatan.jparser.builder.NativeVariant;
import com.github.xpenatan.jparser.builder.tool.LibraryBackend;
import demo.testlib.build.BuildLib;
import com.github.xpenatan.jparser.builder.game.GameBuilder;
import java.util.HashMap;
import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.jar.JarFile;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Exercise the install, Java compilation and JAR layouts directly from the SDK. */
public final class StandaloneAdapters {
    public static void main(String[] args) throws Exception {
        File output = new File("build/standalone");
        Builder library = BuildLib.configure(output);
        var plan = library.plan();
        long platforms = plan.targets().stream().map(t -> t.backend() + "." + t.platform()).distinct().count();
        if (platforms != 14 || plan.targets().size() != 24) throw new AssertionError(plan.targets());
        for (String mode : List.of("Debug", "Release")) {
            String name = mode.toLowerCase(java.util.Locale.ROOT);
            plan.require(LibraryBackend.JNI, name, "android", NativeVariant.SHARED);
            for (var backend : List.of(LibraryBackend.JNI, LibraryBackend.FFM)) {
                for (String os : List.of("windows", "linux", "macos")) {
                    plan.require(backend, name, os, NativeVariant.SHARED);
                }
                var host = plan.require(backend, name, Builder.hostPlatform().split("-")[0], NativeVariant.SHARED);
                if (!mode.equals(plan.request(host, null).build().getConfiguration())) throw new AssertionError(host);
            }
        }
        Files.write(output.toPath().resolve("plan.txt"), plan.describe());
        File generated = plan.generateBindings();
        LibraryArtifacts artifacts = library.artifacts();
        var game = Builder.game(List.of(new File(output, "core.jar")));
        var staticJars = List.of(new File(output, "testlib-cpp-0.1.0-" + Builder.hostPlatform() + "-static.jar"));
        String host = Builder.hostPlatform();
        boolean windows = host.startsWith("windows-");
        var cache = new HashMap<String, String>();
        cache.put("BUILD_SHARED_LIBS", "ON");
        cache.put("CMAKE_BUILD_TYPE", "Release");
        if (windows) cache.put("CMAKE_MSVC_RUNTIME_LIBRARY", "MultiThreadedDLL");
        var link = new GameBuilder.CombinedOptions("cmake_minimum_required(VERSION 3.24)\nproject(jparser_combined LANGUAGES C CXX)",
                cache, "$<LINK_LIBRARY:WHOLE_ARCHIVE,@LIBRARY@>",
                windows ? "" : host.startsWith("macos-") ? "LINKER:-u,_@SYMBOL@" : "LINKER:--undefined=@SYMBOL@", windows);
        File project = game.generateCombinedCMake("standalone_native", LibraryBackend.JNI, staticJars, staticJars,
                new File(output, "cmake/combined"), link);
        File combined = game.buildCombinedNatives(project, new File(output, "combined-work"), new File(output, "combined.jar"));

        List<File> sources = new ArrayList<>();
        for (LibraryBackend backend : LibraryBackend.values()) {
            boolean browser = backend == LibraryBackend.WEB;
            sources.add(artifacts.sources(backend).write(new File(output, "testlib-" + backend.getDirectory() + "-sources.jar")));
            List<File> classpath = new ArrayList<>();
            Arrays.stream(args[browser ? 1 : 0].split(Pattern.quote(File.pathSeparator))).map(File::new).forEach(classpath::add);
            if (backend == LibraryBackend.CPP) Arrays.stream(args[2].split(Pattern.quote(File.pathSeparator))).map(File::new).forEach(classpath::add);
            File compiled = artifacts.compileAdapter(backend, new File(output, "classes/" + backend.getDirectory()), classpath, backend == LibraryBackend.FFM ? 22 : 17);
            File jar = artifacts.adapter(backend, List.of(compiled))
                    .write(new File(output, "testlib-" + backend.getDirectory() + ".jar"));
            if (backend == LibraryBackend.CPP) {
                try (JarFile cpp = new JarFile(jar)) {
                    if (cpp.getEntry("native/jp_demo_testlib_testlib.h") == null) throw new AssertionError("Missing jNative header");
                }
            } else if (browser) {
                try (JarFile classesJar = new JarFile(jar)) {
                    String loaders = LibraryArtifacts.WEB_ASSETS + "/loaders/";
                    if (classesJar.getEntry(loaders + "wasm/testlib.loader.js") == null
                            || classesJar.getEntry(loaders + "js/testlib.loader.js") != null) {
                        throw new AssertionError("Expected only a Wasm loader in the web adapter");
                    }
                }
                File installed = library.buildNative(NativeVariant.WEB);
                File runtime = artifacts.nativePackage(backend, NativeVariant.WEB, installed)
                        .write(new File(output, "testlib-web-0.1.0-wasm-standalone.jar"));
                try (JarFile archive = new JarFile(runtime)) {
                    String marker = archive.getManifest().getMainAttributes().getValue("JParser-Classifier");
                    if (!"testlib-web:wasm-standalone".equals(marker)
                            || !archive.stream().filter(e -> !e.isDirectory()).map(e -> e.getName())
                            .filter(name -> !name.equals(JarFile.MANIFEST_NAME)).sorted().toList().equals(List.of("testlib.js", "testlib.wasm"))) {
                        throw new AssertionError("Incorrect native payload in " + runtime);
                    }
                }
            } else {
                var target = plan.require(backend, "release", Builder.hostPlatform().split("-")[0], NativeVariant.SHARED);
                File shared = plan.buildNative(target, generated, List.of());
                File desktopRuntime = artifacts.desktopRuntime(shared).write(new File(output, "testlib-runtime-" + backend.getDirectory() + ".jar"));
                classpath.add(jar);
                String classifier = backend.nativeClassifier(NativeVariant.SHARED, Builder.hostPlatform());
                File platformJar = new File(output, "testlib-" + backend.getDirectory() + "-0.1.0-" + classifier + ".jar");
                artifacts.nativePackage(backend, NativeVariant.SHARED, shared).write(platformJar);
                // A second architecture may use the same filename at the root of its classifier.
                String otherPlatform = Builder.hostPlatform().split("-", 2)[0] + "-other";
                classpath.add(artifacts.nativePackage(backend, NativeVariant.SHARED, shared, otherPlatform)
                        .write(new File(output, backend.getDirectory() + "-" + otherPlatform + ".jar")));
                runDesktop(backend, output, classpath, platformJar, desktopRuntime, combined);
                if (backend == LibraryBackend.JNI) checkMobileLoaders(output, shared, classpath);
            }
        }
        checkClassLoaders(output, Arrays.stream(args[0].split(Pattern.quote(File.pathSeparator))).map(File::new).toList(), combined);
        LibraryBindings.verify(new File(output, "generated/jparser"), sources);
    }

    private static void checkMobileLoaders(File output, File shared, List<File> classpath) throws Exception {
        File probe = JavaCompilation.compile(List.of(new File("game-src/loader")), classpath,
                new File(output, "games/mobile-loader-check"), 17);
        String paths = probe.getAbsolutePath() + File.pathSeparator
                + classpath.stream().map(File::getAbsolutePath).collect(Collectors.joining(File.pathSeparator));
        File nativeDir = new File(shared, "META-INF/jparser/native/" + Builder.hostPlatform());
        File binary = new File(nativeDir, System.mapLibraryName("testlib"));
        String java = ProcessHandle.current().info().command().orElseThrow();
        for (String mode : List.of("android", "ios", "missing")) {
            File searchPath = mode.equals("missing") ? probe : nativeDir;
            int status = new ProcessBuilder(java, "--enable-native-access=ALL-UNNAMED",
                    "-Djava.library.path=" + searchPath.getAbsolutePath(), "-cp", paths, "demo.game.MobileLoaderCheck",
                    mode, binary.getAbsolutePath()).inheritIO().start().waitFor();
            if (status != 0) throw new AssertionError("Mobile loader check failed for " + mode);
        }
    }

    private static void runDesktop(LibraryBackend backend, File output, List<File> classpath,
                                   File platformJar, File desktopRuntime, File combined) throws Exception {
        File launch = new File("game-src/desktop/" + backend.getDirectory());
        File classes = JavaCompilation.compile(List.of(new File("game-src/core"), launch), classpath,
                new File(output, "games/" + backend.getDirectory()), backend == LibraryBackend.FFM ? 22 : 17);
        classpath.add(classes);
        String main = backend == LibraryBackend.JNI ? "demo.game.JniMain" : "demo.game.FfmMain";
        String java = ProcessHandle.current().info().command().orElseThrow();
        for (File runtime : List.of(platformJar, desktopRuntime, combined)) {
            String paths = classpath.stream().map(File::getAbsolutePath).collect(Collectors.joining(File.pathSeparator));
            var process = new ProcessBuilder(java, "--enable-native-access=ALL-UNNAMED", "-cp",
                    paths + File.pathSeparator + runtime.getAbsolutePath(), main)
                    .redirectError(ProcessBuilder.Redirect.INHERIT).start();
            String result = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            if (process.waitFor() != 0 || !result.equals("pass")) {
                throw new AssertionError(main + " with " + runtime + " reported: " + result);
            }
        }
    }

    private static void checkClassLoaders(File output, List<File> runtime, File combined) throws Exception {
        URL[] dependencies = new URL[runtime.size()];
        for (int i = 0; i < runtime.size(); i++) dependencies[i] = runtime.get(i).toURI().toURL();
        URL[] app = {
                new File(output, "testlib-jni.jar").toURI().toURL(),
                new File(output, "games/jni").toURI().toURL(), combined.toURI().toURL()
        };
        try (var shared = new URLClassLoader(dependencies, ClassLoader.getPlatformClassLoader());
             var first = new URLClassLoader(app, shared);
             var second = new URLClassLoader(app, shared)) {
            Thread thread = Thread.currentThread();
            ClassLoader previous = thread.getContextClassLoader();
            try {
                for (var loader : List.of(first, second)) {
                    thread.setContextClassLoader(loader);
                    loader.loadClass("demo.game.JniMain").getMethod("main", String[].class)
                            .invoke(null, (Object) new String[0]);
                }
            } finally {
                thread.setContextClassLoader(previous);
            }
        }
    }

    private StandaloneAdapters() {
    }
}
