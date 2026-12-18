package demo.game;

import com.github.xpenatan.jnative.BuildType;
import com.github.xpenatan.jnative.CrashReportMode;
import com.github.xpenatan.jnative.NativeBuilder;
import com.github.xpenatan.jnative.NativeSymbols;
import com.github.xpenatan.jnative.NativePlatform;
import com.github.xpenatan.jnative.NativeArtifactKind;
import com.github.xpenatan.jnative.StackTraceMode;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Compiles SharedLib with jNative on the host. Only the game classpath is translated. */
public final class BuildSharedLibApp {
    public static void main(String[] args) throws IOException {
        var classpath = Arrays.stream(args[4].split(Pattern.quote(File.pathSeparator))).map(Path::of)
                .filter(Files::exists).toList();
        Path work = Path.of(args[1]);
        Path artifact = build(args[0], work, classpath, Path.of(args[2]), Path.of(args[3]));
        Files.writeString(work.resolve("artifact.txt"), artifact.toAbsolutePath().toString());
        System.out.println("Built " + artifact);
    }

    static Path build(String name, Path work, List<Path> classpath, Path bindings, Path sdk) throws IOException {
        String target = Files.readString(sdk.resolve("platform.txt")).trim();
        var app = NativeBuilder.create()
                .mainClass("demo.game.SharedLibApp")
                .classpath(classpath)
                .targetFileName(name)
                .buildRoot(work)
                .buildType(BuildType.RELEASE)
                .nativeSymbols(NativeSymbols.NONE)
                .stackTraces(StackTraceMode.JAVA)
                .crashReports(CrashReportMode.OFF)
                .generator(Files.readString(sdk.resolve("generator.txt")).trim())
                .cmakeDefine("JNATIVE_SYMBOLS", "NONE")
                .cmakeDefine("JNATIVE_NATIVE_TRACES", "OFF")
                .cmakeDefine("JNATIVE_CRASH_REPORTS", "OFF")
                .cmakeDefine("CMAKE_PROJECT_TOP_LEVEL_INCLUDES", cmakePath(sdk.resolve("jparser.cmake")))
                .cmakeDefine("JNATIVE_RUNTIME_LIBRARY_DIRECTORIES", cmakePath(sdk.resolve("runtime")))
                .cmakeDefine("JNATIVE_IPO", "OFF")
                .cmakeDefine("JNATIVE_MSVC_COMPILE_JOBS", "4")
                .cmakeBuildArgs("--parallel", "4");
        if (target.startsWith("android-")) {
            app.releaseDirectory(work.resolve("dist")).platform(NativePlatform.ANDROID).generator("")
                    .cmakeDefine("ANDROID_ABI", target.substring("android-".length()))
                    .cmakeDefine("ANDROID_PLATFORM", "android-26")
                    .cmakeDefine("ANDROID_STL", "c++_static");
        } else if (target.startsWith("ios-")) {
            app.releaseDirectory(work.resolve("dist"))
                    .platform(target.startsWith("ios-simulator-") ? NativePlatform.IOS_SIMULATOR : NativePlatform.IOS)
                    .outputKind(NativeArtifactKind.EXECUTABLE)
                    .cmakeDefine("CMAKE_OSX_ARCHITECTURES", target.substring(target.lastIndexOf('-') + 1))
                    .cmakeDefine("CMAKE_OSX_DEPLOYMENT_TARGET", "15.0")
                    .cmakeDefine("CMAKE_XCODE_ATTRIBUTE_CODE_SIGNING_ALLOWED", "NO");
        } else if (target.equals("web")) {
            app.releaseDirectory(work.resolve("dist")).platform(NativePlatform.WEB).stackTraces(StackTraceMode.NONE)
                    .cmakeDefine("CMAKE_CXX_FLAGS", "-sWASM_LEGACY_EXCEPTIONS=0")
                    .cmakeDefine("CMAKE_CXX_FLAGS_RELEASE", "-O1 -DNDEBUG");
        } else {
            app.mainClass("demo.game.CppMain");
            var os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
            if (!os.startsWith("windows")) {
                app.cmakeDefine("CMAKE_BUILD_WITH_INSTALL_RPATH", "ON")
                        .cmakeDefine("CMAKE_INSTALL_RPATH", os.startsWith("mac") ? "@loader_path" : "$ORIGIN");
            }
            // Verify the final link contains just one copy of the shared dependency.
            app.cmakeDefine("CMAKE_EXE_LINKER_FLAGS", os.startsWith("windows") ? "/MAP"
                    : os.startsWith("mac") ? "-Wl,-map,shared-game.map" : "-Wl,-Map=shared-game.map");
        }
        try (var headers = Files.list(bindings.resolve("native"))) {
            headers.sorted().forEach(app::nativeFile);
        }
        Files.readAllLines(bindings.resolve("exports.txt")).forEach(app::exportClass);
        return app.build().artifact().path();
    }

    private static String cmakePath(Path file) {
        return file.toAbsolutePath().toString().replace('\\', '/');
    }

    private BuildSharedLibApp() {}
}
