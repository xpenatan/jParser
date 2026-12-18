package demo.game;

import com.github.xpenatan.jparser.builder.Builder;
import com.github.xpenatan.jparser.builder.JavaCompilation;
import com.github.xpenatan.jparser.builder.NativeVariant;
import com.github.xpenatan.jparser.builder.game.GameBuilder;
import demo.tools.BuildNativeApp;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/** Build and run TestLib using only the published Builder SDK and the jNative toolchain. */
public final class StandaloneGame {
    public static void main(String[] args) throws Exception {
        if (StandaloneGame.class.getClassLoader().getResource("org/gradle/api/Project.class") != null) {
            throw new AssertionError("The standalone build classpath contains Gradle");
        }
        File library = new File("build/standalone");
        File output = new File("build/game");
        List<File> apis = List.of(new File(library, "core.jar"));

        GameBuilder game = Builder.game(apis);
        var testlib = game.libraries().get(0);
        if (!testlib.getRecipeCoordinate().equals("example.testlib:testlib-recipe:0.1.0")) {
            throw new AssertionError(testlib);
        }
        var staticJars = List.of(new File(library, "testlib-cpp-0.1.0-" + Builder.hostPlatform() + "-static.jar"));
        File bindings = game.generateBindings(staticJars, new File(output, "bindings"));
        File sdk = game.prepareSdk(NativeVariant.STATIC, staticJars, bindings, new File(output, "sdk"));

        List<File> runtime = new ArrayList<>();
        runtime.addAll(classpath(args[0]));
        File classes = JavaCompilation.compile(List.of(new File("game-src/core"), new File("game-src/desktop/cpp"), new File(bindings, "java")),
                runtime, new File(output, "classes"), 17);
        runtime.add(classes);
        var executable = BuildNativeApp.build("demo.game.CppMain", "testlib-game", new File(output, "jnative").toPath(),
                runtime.stream().map(File::toPath).toList(), bindings.toPath(), sdk.toPath());
        Process process = new ProcessBuilder(executable.toString()).directory(executable.getParent().toFile())
                .inheritIO().start();
        if (process.waitFor() != 0) throw new IllegalStateException("TestLib game failed");
    }

    private static List<File> classpath(String value) {
        return Arrays.stream(value.split(Pattern.quote(File.pathSeparator))).map(File::new).toList();
    }

    private StandaloneGame() {
    }
}
