package demo.ios;

import com.github.xpenatan.jnative.BuildType;
import com.github.xpenatan.jnative.CrashReportMode;
import com.github.xpenatan.jnative.NativeBuilder;
import com.github.xpenatan.jnative.NativeArtifactKind;
import com.github.xpenatan.jnative.NativePlatform;
import com.github.xpenatan.jnative.NativeSymbols;
import com.github.xpenatan.jnative.StackTraceMode;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.regex.Pattern;

public final class BuildSharedLibApp {
    public static void main(String[] args) throws IOException {
        Path work = Path.of(args[1]);
        Path bindings = Path.of(args[2]);
        Path sdk = Path.of(args[3]);
        String target = Files.readString(sdk.resolve("platform.txt")).trim();
        var classpath = Arrays.stream(args[4].split(Pattern.quote(File.pathSeparator))).map(Path::of)
                .filter(Files::exists).toList();

        var app = NativeBuilder.create()
                .mainClass("demo.game.SharedLibApp")
                .classpath(classpath)
                .targetFileName(args[0])
                .buildRoot(work)
                .releaseDirectory(work.resolve("dist"))
                .buildType(BuildType.RELEASE)
                .nativeSymbols(NativeSymbols.NONE)
                .stackTraces(StackTraceMode.JAVA)
                .crashReports(CrashReportMode.OFF)
                .platform(target.startsWith("ios-simulator-") ? NativePlatform.IOS_SIMULATOR : NativePlatform.IOS)
                .outputKind(NativeArtifactKind.EXECUTABLE)
                .generator(Files.readString(sdk.resolve("generator.txt")).trim())
                .cmakeDefine("CMAKE_OSX_ARCHITECTURES", target.substring(target.lastIndexOf('-') + 1))
                .cmakeDefine("CMAKE_OSX_DEPLOYMENT_TARGET", "15.0")
                .cmakeDefine("CMAKE_XCODE_ATTRIBUTE_CODE_SIGNING_ALLOWED", "NO")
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

    private BuildSharedLibApp() {}
}
