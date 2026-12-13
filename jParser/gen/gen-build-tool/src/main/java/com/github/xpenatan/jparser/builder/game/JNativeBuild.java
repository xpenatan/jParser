package com.github.xpenatan.jparser.builder.game;

import com.github.xpenatan.jparser.builder.Builder;
import com.github.xpenatan.jparser.builder.cmake.CMakeImports;
import com.github.xpenatan.jparser.builder.io.BuildFiles;
import com.github.xpenatan.jparser.builder.io.BuildProcess;
import com.github.xpenatan.jparser.model.RecipeIO;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Compiles game bytecode with its generated adapters and collects the executable and runtime libraries. */
public final class JNativeBuild {
    public static final String COMPILER_MAIN = "com.github.xpenatan.jnative.cli.Main";
    private final String target;
    private final String mainClass;
    private final Collection<? extends File> classpath;
    private final File generated;
    private final File sdk;
    private final File work;
    private final List<String> cmakeArguments;

    public JNativeBuild(String application, String mainClass, Collection<? extends File> classpath, File generated, File sdk, File work) {
        this(application, mainClass, classpath, generated, sdk, work, List.of());
    }

    public JNativeBuild(String application, String mainClass, Collection<? extends File> classpath, File generated, File sdk, File work,
                        List<String> cmakeArguments) {
        target = targetName(application);
        this.mainClass = mainClass;
        this.classpath = List.copyOf(classpath);
        this.generated = generated;
        this.sdk = sdk;
        this.work = work;
        this.cmakeArguments = List.copyOf(cmakeArguments);
    }

    public String getTarget() { return target; }

    public static String targetName(String application) { return application.replaceAll("[^A-Za-z0-9_-]", "_"); }

    public static String executableName(String application) {
        return targetName(application) + (Builder.hostPlatform().startsWith("windows") ? ".exe" : "");
    }

    public List<String> compilerArguments() {
        return BuildFiles.io(() -> {
            var args = new ArrayList<>(List.of("build", "--release", "--classpath",
                    classpath.stream().filter(File::exists).map(File::getAbsolutePath).collect(Collectors.joining(File.pathSeparator)),
                    "--main", mainClass, "--target", target, "--output", compilerDirectory().getAbsolutePath(),
                    "--cmake-arg=-DCMAKE_PROJECT_TOP_LEVEL_INCLUDES=" + CMakeImports.path(new File(sdk, "jparser.cmake")),
                    "--cmake-arg=-DJNATIVE_IPO=OFF", "--cmake-arg=-DJNATIVE_MSVC_COMPILE_JOBS=4",
                    "--cmake-build-arg=--parallel", "--cmake-build-arg=4"));
            cmakeArguments.forEach(arg -> args.add("--cmake-arg=" + arg));
            String generator = Files.readString(sdk.toPath().resolve("generator.txt")).trim();
            if (!generator.isEmpty()) args.addAll(List.of("--generator", generator));
            var runtime = new File(sdk, "runtime");
            if (runtime.isDirectory()) args.add("--cmake-arg=-DJNATIVE_RUNTIME_LIBRARY_DIRECTORIES=" + CMakeImports.path(runtime));
            if (generator.startsWith("Visual Studio")) {
                args.addAll(List.of("--native-symbols", "NONE", "--stack-traces", "JAVA", "--crash-reports", "OFF",
                        "--cmake-arg=-DJNATIVE_SYMBOLS=NONE", "--cmake-arg=-DJNATIVE_NATIVE_TRACES=OFF", "--cmake-arg=-DJNATIVE_CRASH_REPORTS=OFF"));
            }
            for (var file : generatedFiles("native")) args.addAll(List.of("--native", file.getAbsolutePath()));
            for (var file : generatedFiles("resolved")) {
                var model = RecipeIO.read(file.toPath());
                if (model.usesListeners()) args.addAll(List.of("--export-class", model.javaPackage() + "." + model.prefix() + "JNative"));
            }
            return args;
        });
    }

    private List<File> generatedFiles(String folder) {
        var files = new File(generated, folder).listFiles();
        return files == null ? List.of() : Arrays.stream(files).sorted(Comparator.comparing(File::getName)).toList();
    }

    // The compiler retains copied shared libraries between builds. Cache each runtime library set separately.
    private File compilerDirectory() {
        String[] runtime = new File(sdk, "runtime").list();
        if (runtime == null || runtime.length == 0) return new File(work, "static");
        Arrays.sort(runtime);
        return new File(work, RecipeIO.digest(String.join("\n", runtime)).substring(0, 12));
    }

    public File build(Collection<? extends File> compilerClasspath, File distribution) {
        if (compilerClasspath.isEmpty()) throw new IllegalArgumentException("Missing jNative compiler classpath");
        var java = new File(System.getProperty("java.home"), "bin/" + executableName("java"));
        String path = compilerClasspath.stream().map(File::getAbsolutePath).collect(Collectors.joining(File.pathSeparator));
        var args = new ArrayList<>(List.of("-cp", path, COMPILER_MAIN));
        args.addAll(compilerArguments());
        BuildFiles.temporary(temporary -> {
            var argfile = temporary.toPath().resolve("compiler.args");
            Files.writeString(argfile, args.stream().map(arg -> "\"" + arg.replace("\\", "\\\\").replace("\"", "\\\"") + "\"")
                    .collect(Collectors.joining("\n")));
            BuildProcess.run(List.of(java.getAbsolutePath(), "@" + argfile), Map.of());
            return null;
        });
        return stageExecutable(distribution);
    }

    public File stageExecutable(File distribution) {
        String exe = executableName(target);
        var binary = new File(compilerDirectory(), "native/release/" + exe);
        if (!binary.isFile()) throw new IllegalStateException("jNative did not produce " + binary);
        var inputs = new ArrayList<>(List.of(work, sdk, generated, binary));
        inputs.addAll(classpath);
        BuildFiles.protectInputs(distribution, inputs);
        var installed = BuildFiles.publish(distribution, stage -> {
            try (var files = Files.list(binary.toPath().getParent())) {
                for (var file : files.filter(Files::isRegularFile).toList()) {
                    String name = file.getFileName().toString();
                    if (name.equals(exe) || name.endsWith(".dll") || name.endsWith(".so") || name.contains(".so.") || name.endsWith(".dylib")) {
                        Files.copy(file, stage.toPath().resolve(name));
                    }
                }
            }
            new File(stage, exe).setExecutable(true);
        });
        return new File(installed, exe);
    }
}
