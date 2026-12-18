# jParser 2.0

jParser generates Java bindings for C and C++ libraries from WebIDL, Java source, or both. Use the Gradle plugin or call the Java Builder SDK directly. Both use the same generators and native build tools.

Use `jParser { }` in both the [library builder](examples/TestLib/lib/builder/build.gradle.kts) and the [application launcher](examples/TestLib/app/platform/desktop/jni/build.gradle.kts). Apply `com.github.xpenatan.jParser` in the builder module and `com.github.xpenatan.jParser.consumer` in the launcher module.

The [TestLib example](examples/TestLib) starts with [WebIDL](examples/TestLib/lib/builder/src/main/cpp/TestLib.idl) and a [library build script](examples/TestLib/lib/builder/build.gradle.kts). The game compiles against the generated API in `lib/core`. The JVM launchers select the JNI or Foreign Function & Memory (FFM) binding. The C++ launcher builds an executable with jNative.

## One app with JNI, FFM and C++ targets

TestLib compiles its [app core](examples/TestLib/app/core/build.gradle.kts) once against the portable API. The [JNI](examples/TestLib/app/platform/desktop/jni/build.gradle.kts), [FFM](examples/TestLib/app/platform/desktop/ffm/build.gradle.kts) and [C++](examples/TestLib/app/platform/desktop/cpp/build.gradle.kts) launchers each select one implementation. Each launcher is a regular Gradle module with a Java entry point and one `build.gradle.kts`.

| Target | What jParser supplies | What the app runs |
| --- | --- | --- |
| JNI or FFM | The selected Java binding and host native library | The app's JVM launcher |
| C++ with static linking | Generated imports, callback exports, headers and static SDK | An executable linked by the app's jNative build |
| C++ with shared linking | The same bindings, shared SDK and runtime libraries | The jNative executable with the required shared libraries |

For C++, the consumer plugin provides `generateJNativeBindings`, `prepareJNativeStaticSdk` and `prepareJNativeSharedSdk`. These tasks work without an application entry point. The app passes [CppMain](examples/TestLib/app/platform/desktop/cpp/src/main/java/demo/game/CppMain.java) to the [Java build tool shared by the examples](examples/tools/jnative/src/main/java/demo/tools/BuildNativeApp.java), which calls jNative. See [the binding and SDK outputs](docs/architecture.md#jnative) for integration details.

## Build

Use JDK 25 and the Gradle wrapper from the repository root. On Windows, replace `./gradlew` with `.\gradlew.bat`. The published SDK targets Java 17. Compiling FFM bindings requires JDK 22 or newer.

To build the SDK and Gradle plugins and run the SDK tests, use the root `:build` task.

```sh
./gradlew :build :gradle-plugin:verifyGradleLayout
```

To run TestLib on the desktop, install CMake and a C++17 compiler, then choose a launcher. Each command generates the bindings, builds the native library and runs the game. A successful run prints `pass`.

```sh
./gradlew :examples:TestLib:app:platform:desktop:jni:run
./gradlew :examples:TestLib:app:platform:desktop:ffm:run
./gradlew :examples:TestLib:app:platform:desktop:cpp:runJNativeStatic
./gradlew :examples:TestLib:app:platform:desktop:cpp:runJNativeShared
```

The C++ examples use Java stack traces and omit native diagnostics archives in release builds. The launcher puts the executable and any shared libraries in its own `build/dist/jnative-static` or `build/dist/jnative-shared` directory. The same commands work with `ManualLib` and `SharedLib`. SharedLib demonstrates a mixed link by default. Pass `-PallStatic` to its `runJNativeStatic` task to link all four libraries statically.

To inspect the generated Java sources without compiling native code, run `./gradlew :examples:TestLib:lib:builder:generateBindings`. The generator writes to `src/main/java` in `lib/core` and `lib/bindings/{jni,ffm,cpp,web}`. Edit the original inputs. The `clean` task removes generated Java files and keeps handwritten sources.

## Web examples

Activate the Emscripten SDK in the build shell. The web build uses `EMSDK`, Emscripten's WebIDL Binder, Python, Node.js and Make. On Windows, use MinGW Make. Start one server at a time.

```sh
./gradlew :examples:TestLib:app:platform:web:js:run
./gradlew :examples:TestLib:app:platform:web:wasm:run
```

Open [localhost:8000](http://127.0.0.1:8000/) and check the browser console for `pass` or `fail`. Both targets use the same [HTML and JavaScript entry point](examples/TestLib/app/core/src/main/resources). The JS target loads Emscripten's JavaScript output. The Wasm target loads its JavaScript glue and WebAssembly binary.

## Verify the checkout

The example suite runs [TestLib](examples/TestLib), [ManualLib](examples/ManualLib) and [SharedLib](examples/SharedLib) on JNI, FFM, jNative (static and shared), JavaScript and WebAssembly. It needs the desktop and web tools above. Install Chromium once with `./gradlew :gradle-plugin:installChromium` or set `JPARSER_BROWSER` to an existing Chromium executable.

Use `build` without a leading colon to build every module, including the examples.

```sh
./gradlew clean
./gradlew build :verifyExamples
```

| Task | What it checks |
| --- | --- |
| `:verifyWebIdl` | Compiles the Emscripten Binder output and runs a TestLib smoke test in Node.js. |
| `:gradle-plugin:verifySnapshotConsumer` | Resolves the locally staged SDK and plugin markers and builds an independent consumer. |
| `:verifyJParser2` | Runs the example suite, standalone Java Builder, packaging checks and jNative C++ executables with static and shared linking. |

## Snapshots

Run `./gradlew :prepareSnapshot` to stage the Maven artifacts locally in `build/snapshot-deploy`. The default version is the first seven characters of the Git commit followed by `-SNAPSHOT`. Local edits use the same version until the commit changes.

The [Build workflow](.github/workflows/build.yml) checks pushes and pull requests targeting `master` or `2.0`. To publish a verified snapshot, manually run **Build** on one of those branches and enable **Upload the verified commit snapshot**. Automatic builds only run the checks.

See the [architecture and examples](docs/architecture.md) for the Java and Gradle APIs and [native packaging](docs/native-packaging.md) for the classifier JAR layouts.
