package demo.web;

import com.github.xpenatan.jnative.BuildType;
import com.github.xpenatan.jnative.CrashReportMode;
import com.github.xpenatan.jnative.NativeBuilder;
import com.github.xpenatan.jnative.NativePlatform;
import com.github.xpenatan.jnative.NativeSymbols;
import com.github.xpenatan.jnative.StackTraceMode;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.regex.Pattern;

public final class BuildManualLibApp {
    public static void main(String[] args) throws IOException {
        Path work = Path.of(args[1]);
        Path bindings = Path.of(args[2]);
        Path sdk = Path.of(args[3]);
        var classpath = Arrays.stream(args[4].split(Pattern.quote(File.pathSeparator))).map(Path::of)
                .filter(Files::exists).toList();

        var app = NativeBuilder.create()
                .mainClass("demo.game.ManualLibApp")
                .classpath(classpath)
                .targetFileName(args[0])
                .buildRoot(work)
                .releaseDirectory(work.resolve("dist"))
                .buildType(BuildType.RELEASE)
                .nativeSymbols(NativeSymbols.NONE)
                .stackTraces(StackTraceMode.NONE)
                .crashReports(CrashReportMode.OFF)
                .platform(NativePlatform.WEB)
                .generator(Files.readString(sdk.resolve("generator.txt")).trim())
                .cmakeDefine("CMAKE_CXX_FLAGS", "-sWASM_LEGACY_EXCEPTIONS=0")
                .cmakeDefine("CMAKE_CXX_FLAGS_RELEASE", "-O1 -DNDEBUG")
                .cmakeDefine("CMAKE_PROJECT_TOP_LEVEL_INCLUDES", sdk.resolve("jparser.cmake").toAbsolutePath().toString().replace('\\', '/'))
                .cmakeDefine("JNATIVE_IPO", "OFF")
                .cmakeBuildArgs("--parallel", "4");
        try (var headers = Files.list(bindings.resolve("native"))) {
            headers.sorted().forEach(app::nativeFile);
        }
        Files.readAllLines(bindings.resolve("exports.txt")).forEach(app::exportClass);
        Path artifact = app.build().artifact().path();
        Files.writeString(work.resolve("artifact.txt"), artifact.toAbsolutePath().toString());
        System.out.println("Built " + artifact);
    }

    private BuildManualLibApp() {}
}
