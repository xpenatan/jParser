# jParser

jParser generates Java bindings for C and C++ from [WebIDL](examples/TestLib/lib/builder/src/main/cpp/TestLib.idl), handwritten Java declarations, or both. The [Gradle plugin](examples/TestLib/lib/builder/build.gradle.kts) calls the same [Java Builder SDK](examples/TestLib/lib/builder/src/main/java/demo/testlib/build/BuildLib.java) you can run directly.

## Choose the library targets

Apply `com.github.xpenatan.jParser` in the library builder. The example below shows a desktop subset of TestLib. The [complete builder](examples/TestLib/lib/builder/build.gradle.kts) includes Android, iOS, both web paths, compiler and linker flags, a second JNI build, source paths, filters and an optional prebuilt engine.

```kotlin
jParser {
    shared {
        mavenGroup.set("example.testlib")
        libName.set("testlib")
        packageName.set("demo.testlib")
        facadeName.set("TestLib")
        idlFile.set(file("src/main/cpp/TestLib.idl"))
        nativeHeader.set("testlib/TestLib.hpp")
        cppSourcePath("src/main/cpp/source/TestLib")
        cmake("-DCMAKE_CXX_STANDARD=20") // Builder default is 17. TestLib uses <=>.
    }

    jni("release") {
        primaryArtifact()
        cmake("-DCMAKE_BUILD_TYPE=Release", "-DBUILD_SHARED_LIBS=ON")
        windows {}
        linux {}
        macos {}
    }
    ffm("release") {
        primaryArtifact()
        cmake("-DCMAKE_BUILD_TYPE=Release", "-DBUILD_SHARED_LIBS=ON")
        windows {}
        linux {}
        macos {}
    }
    cpp("release_shared") {
        primaryArtifact()
        generateTask(true)
        cmake("-DCMAKE_BUILD_TYPE=Release", "-DBUILD_SHARED_LIBS=ON")
        windows {}
        linux {}
        macos {}
    }
    cpp("release_static") {
        primaryArtifact()
        generateTask(true)
        cmake("-DCMAKE_BUILD_TYPE=Release", "-DBUILD_SHARED_LIBS=OFF")
        windows {}
        linux {}
        macos {}
    }
}
```

### Builder defaults

The Gradle DSL forwards your settings to the [Java Builder](jParser/gen/gen-build-tool/src/main/java/com/github/xpenatan/jparser/builder/Builder.java). Both entry points use the same defaults.

| Setting | Default | Override in Gradle |
| --- | --- | --- |
| ABI major | 1 | `abiMajor.set(2)` |
| C++ standard | 17 | `cmake("-DCMAKE_CXX_STANDARD=20")` |
| Generated CMake header | CMake 3.20, C and CXX | `cmakeLists("cmake_minimum_required(VERSION 3.25)", "project(engine LANGUAGES CXX)")` |
| Windows and Linux | x86_64 | `linux { architectures("aarch64") }` |
| macOS | x86_64 and aarch64 | `macos { architectures("aarch64") }` |
| Android and iOS | Explicit architectures required | `android { architectures("arm64-v8a") }` |
| Toolchain | Unset | `android { androidNdkToolchain() }` or `web { emscriptenToolchain() }` |
| WebIDL Binder check | Off | `web { webIdlBinder("python") }` |
| Install RPATH | Empty in CMake | `linux { cmake("-DCMAKE_INSTALL_RPATH=\$ORIGIN") }` or `macos { cmake("-DCMAKE_INSTALL_RPATH=@loader_path") }` |

The [SDK helpers](docs/architecture.md#native-build-settings) use `ANDROID_NDK_HOME` and `EMSDK` when set. Add an install RPATH only when a library needs to find another shared library beside it, as in the [SharedLib writer](examples/SharedLib/libB/builder/build.gradle.kts).

```kotlin
shared {
    cmake("-DTRACE=ON")                        // Add a setting
    linux { cmake("-DTRACE=OFF") }             // Replace it on Linux
    windows { cmake("-U", "TRACE") }           // Remove it on Windows
    macos { cmake("-U", "CMAKE_CXX_STANDARD") } // Use the project's standard
}
```

`cmake("-DTRACE=")` keeps an empty value. `clearCmake()` resets inherited `-D` and `-G` arguments, including C++17. Reapply required linkage after a reset. Use `cmakeLists()` separately to omit the generated header. See [Java and Gradle configuration](docs/architecture.md#native-build-settings).

Omit a platform to skip it. JNI, FFM and C++ require `BUILD_SHARED_LIBS` for packaging. `OFF` selects static and `ON` selects shared. A platform can override the binding setting. A configuration name only labels the task and its outputs. The examples use shared libraries for JVM loading and static SDKs for iOS and C++ web.

`shared {}` supplies defaults without enabling a target. List available groups with `./gradlew :examples:TestLib:lib:builder:tasks`. For one group use `--group jparser_cpp_android`. All configured platforms appear on every host. The commands below use Windows x64. For desktop compilation, choose the task matching the machine running Gradle. iOS compilation requires macOS and Xcode. Generation-only tasks can export desktop and iOS CMake projects on any host.

`web("release") {}` generates a Java browser binding backed by an Emscripten Wasm library. Add compiler and linker options directly in `web`. The `web {}` platform inside `cpp("release_static")` supplies the SDK for a jNative browser app with `BUILD_SHARED_LIBS=OFF`. You can enable either path or both.

Omitted build types, generators, C standards and compiler flags are left to CMake and the toolchain. Use `cmake("-G", "Ninja")` to choose a generator. The Android examples require Ninja on PATH. Web examples pass `linkerFlags("-sEXPORTED_FUNCTIONS=@JP_WEB_EXPORTS@")` to export the generated binding symbols. The compiler and linker control native debug information. Use `cmake`, `cFlags`, `cppFlags` and `linkerFlags` in the relevant platform block for [toolchain-specific settings](docs/architecture.md#native-debug-symbols).

### Named builds

Every binding requires a nonblank configuration name. Repeat the block with a different name for each build. TestLib, ManualLib and all four SharedLib builders declare two JNI configurations.

```kotlin
jni("debug") {
    generateTask(true)
    cmake("-DCMAKE_BUILD_TYPE=Debug", "-DBUILD_SHARED_LIBS=ON")
    windows {}
    linux {}
    macos {}
}

jni("release") {
    primaryArtifact()
    cmake("-DCMAKE_BUILD_TYPE=Release", "-DBUILD_SHARED_LIBS=ON")
    windows {}
    linux {}
    macos {}
}
```

The name labels tasks and normally adds a classifier suffix. The examples use `primaryArtifact()` to publish release under the base classifier. The `cmake` line selects the build type. Both builds share the same Java binding and replace the same local native JAR.

```sh
./gradlew jni_windows_x64_debug
./gradlew :examples:TestLib:app:platform:desktop:jni:run
./gradlew jni_windows_x64_release
./gradlew :examples:TestLib:app:platform:desktop:jni:run
```

Replace `TestLib` with `ManualLib` or `SharedLib` to run those examples. The app always uses the last successful desktop build. Running the debug builder again switches back to debug even when Gradle reuses a cached JAR.

See [native build settings](docs/architecture.md#native-build-settings) for platform overrides and the Java Builder API.

### FFM generation

The [Java Builder](jParser/gen/gen-build-tool/src/main/java/com/github/xpenatan/jparser/builder/Builder.java) resolves the generation settings once for all named FFM builds. The Gradle plugin forwards the same [FFM options](jParser/gen/gen-build-tool/src/main/java/com/github/xpenatan/jparser/builder/FfmBindingOptions.java). Only named builds select native targets. Omitting all named FFM builds skips FFM generation and removes its generated files on the next binding generation.

```kotlin
import com.github.xpenatan.jparser.builder.CriticalMode

// Inside jParser in the TestLib builder
shared {
    ffm {
        criticalMethodListener { method ->
            if (method.key() == "ValueView.read()I") CriticalMode.ENABLE
            else CriticalMode.INHERIT
        }
        directBuffer("Transfers.paintBytes(Ljava/nio/ByteBuffer;)V", "data")
        cStringInput("TextProbe.echoText(Ljava/lang/String;)Ljava/lang/String;", "text")
        cStringReturn("TextProbe.echoText(Ljava/lang/String;)Ljava/lang/String;", 4096)
        symbolMap(true)
    }
}
```

```java
library.shared(s -> s.ffm(f -> {
    f.criticalMethodListener(method -> method.key().equals("ValueView.read()I")
            ? CriticalMode.ENABLE : CriticalMode.INHERIT);
    f.directBuffer("Transfers.paintBytes(Ljava/nio/ByteBuffer;)V", "data");
    f.cStringInput("TextProbe.echoText(Ljava/lang/String;)Ljava/lang/String;", "text");
    f.cStringReturn("TextProbe.echoText(Ljava/lang/String;)Ljava/lang/String;", 4096);
    f.symbolMap(true);
}));
```

| Setting | Default and contract |
|---|---|
| `defaultCritical`, `criticalAccessors`, `criticalMethodListener` | Ordinary downcalls. Enable critical mode only for audited, very short calls that never block or call Java in **any** build. `DISABLE` overrides automatic selection. `clearCriticalMethodListener()` removes the listener. |
| `directBuffer` | Copy the remaining bytes. Opting in passes a direct buffer slice as a pointer and an explicit byte count. The native method must accept both arguments and finish using them before return. |
| `cStringInput`, `cStringReturn` | Use length-aware string storage. Opting in borrows UTF-8 pointers for one call. The return bound includes the NUL terminator. The native pointer must remain valid through decoding. |
| `obfuscateSymbols`, `symbolSalt`, `symbolMap` | Inherit library symbol naming, empty salt, no report. `symbolMap(true)` writes `reports/jparser/ffm/FFMGlue.mapping.txt` under the builder output directory. `inheritSymbolNames()` clears the override. |
| `downcallHelper`, `nativeUtils`, `logMethod` | Off. Enable manual downcalls, bounded memory copies or generation-time decision logging separately. |

Use `removeDirectBuffer(method, parameter)`, `removeCStringInput(method, parameter)` and `removeCStringReturn(method)` to clear individual rules. A new value for an existing setting replaces its previous value. A method body marked `[-FFM;-NATIVE]` overrides the shared C++ implementation for FFM.

Use `idlRenaming { name -> name.replaceFirstChar { it.lowercaseChar() } }` inside `shared` to expose `SetUsage` as `setUsage`. The Gradle plugin forwards the listener to the Java Builder's `idlRenaming` method. The Builder applies a trailing alias such as `void Destroy(); //[-RENAME=destroyHandle]`, removes overload suffixes such as `__1`, then calls `getIDLMethodName`. Constructors and owned factories keep their creation names. Native calls keep their original names or their `BindTo` targets. Enum entries also accept a trailing alias, for example `"Mode_Read", //[-RENAME=Read]`.

The outer `shared` scope also accepts `ownedString`, `subPackage`, `finalClass` and `generationDebugListener`. Each is opt-in. An owned string transfers a separate allocation to the native receiver, which must free it with `delete[]`. Every generated wrapper inherits `native_releaseOwnership()`, `native_takeOwnership()`, `native_reset()` and `native_copy(NativeObject)` from `NativeObject`. After releasing ownership of a wrapper, invalidate it with `native_reset()` before external deletion. See the matching [TestLib Gradle](examples/TestLib/lib/builder/build.gradle.kts) and [plain Java](examples/TestLib/lib/builder/src/main/java/demo/testlib/build/BuildLib.java) examples.

## Native objects

Generated wrappers extend `NativeObject`. For owned objects, call `dispose()` in a `finally` block. The plain `close()` alias remains available. Generated wrappers no longer implement `AutoCloseable`. Borrowed views expire with their parent or callback. Binding checks throw `com.github.xpenatan.jparser.api.JParserException`. Rebuild consumers and bindings together with the matching `api-core`.

## Sharing native buffers

The published `api-core` dependency supplies [NativeObject](jParser/api/api-core/src/main/java/com/github/xpenatan/jparser/api/NativeObject.java), [NativeBuffer](jParser/api/api-core/src/main/java/com/github/xpenatan/jparser/api/NativeBuffer.java) and the [shared storage helpers](jParser/api/api-core/src/main/java/com/github/xpenatan/jparser/api/helper). The Builder includes it for each binding. No helper list or app plugin is required.

```java
// SharedLib. The writer receives the original pointer plus four bytes.
var state = core.create(0);
try {
    NativeBuffer slice = state.dataBuffer().slice(4, 4);
    long received = writer.stamp(slice);
    if (received != state.data() + 4 || reader.firstByte(slice) != 89) {
        throw new IllegalStateException("Expected an in-place native write");
    }
} finally {
    state.dispose();
}
```

For an owned allocation, use the loaded library's `memory()` factory.

```java
try (var bytes = core.memory().bytes(8)) {
    bytes.set(0, (byte)42);
    int first = reader.firstByte(bytes.bytes());
}
```

The callee borrows the bytes during the call. Keep the owner alive and invalidate views before external reallocation or a frame change. The runtime rejects stale views, writes to read-only buffers and access across different Wasm memories. Explicit `copyFrom` and `copyTo` still copy data. The buffer overload skips payload copies at the binding boundary. A consumer such as a GPU queue can still copy or upload the bytes internally.

See the [WebIDL declarations and lifetime rules](docs/architecture.md#shared-native-buffers), [SharedLib scenario](examples/SharedLib/app/core/src/main/java/demo/game/scenarios/SharedBuffers.java) and [TestLib scenario](examples/TestLib/app/core/src/main/java/demo/game/scenarios/RuntimeCalls.java). Run `./gradlew :gradle-plugin:verifySharedBuffers` to check TestLib and SharedLib together with JNI and FFM in both directions.

## One app, multiple bindings

[TestLib](examples/TestLib), [ManualLib](examples/ManualLib) and [SharedLib](examples/SharedLib) each run their own portable Java checks from `app/core`. Every launcher has one `build.gradle.kts`. The application chooses the entry point and compiler. Only library builders apply jParser. Desktop Java apps get the binding classes and the existing host classifier through an ordinary project dependency.

| Binding | Library output | Example launchers |
| --- | --- | --- |
| JNI | Java adapter and shared library | Windows, Linux, macOS and Android APK |
| FFM | Java 22+ adapter and shared library | Windows, Linux and macOS |
| C++ desktop | jNative imports, headers, link metadata and static or shared SDK | Windows, Linux and macOS, with both linkage modes |
| C++ mobile | Static SDK for the selected architecture | Android executable and iOS simulator executable, plus a device build |
| C++ web | Emscripten static archive and final-link inputs | jNative builds a browser executable with Emscripten |
| Web | Java adapter, native Wasm and required JavaScript glue | TeaVM JavaScript and Wasm GC apps in Chromium |

Each C++ platform launcher calls jNative directly. The [C++ launcher](examples/TestLib/app/platform/desktop/cpp/build.gradle.kts) passes the application classpath, bindings and prepared SDK to [TestLib’s Java build](examples/TestLib/app/platform/desktop/cpp/src/main/java/demo/game/BuildTestLibApp.java). The build selects the entry point and compiles the executable. Static linking embeds the selected library. Shared linking distributes the library next to the executable. SharedLib mixes both by default. Pass `-PallStatic` to link its four libraries statically.

## Build and run

Use JDK 25 and the repository wrapper. On Windows use `.\gradlew.bat`. The published Builder SDK targets Java 17. Native builds use CMake and a C++ compiler. TestLib passes `cmake("-DCMAKE_CXX_STANDARD=20", "-DCMAKE_CXX_STANDARD_REQUIRED=ON")` because it uses `<=>`.

To build TestLib for desktop JNI, run one task from the checkout root.

```sh
./gradlew :examples:TestLib:lib:builder:jni_windows_x64_release
```

The builder generates the enabled sources, compiles the common API and JNI binding, and packages the host library. Find the Java JAR and the host classifier JAR under `examples/TestLib/lib/bindings/jni/build/libs`. The [builder](examples/TestLib/lib/builder/build.gradle.kts) owns generation and native compilation. The [JNI binding](examples/TestLib/lib/bindings/jni/build.gradle.kts) declares its classifier JARs and adds the selected host archive to `runtimeElements`. A desktop app needs only `implementation(project(":examples:TestLib:lib:bindings:jni"))` for the binding.

In the Gradle tool window, open the library builder’s Tasks node and select the binding and platform.

| Group | Build task | Output |
| --- | --- | --- |
| `jparser_jni_windows` | `jni_windows_x64_debug`, `jni_windows_x64_release` | JNI and the selected named library |
| `jparser_jni_linux` | `jni_linux_x64_release` | Linux JNI library, also available with `_debug` |
| `jparser_jni_macos` | `jni_macos_arm64_release`, `jni_macos_x64_release` | Apple Silicon and Intel JNI libraries, each with both named variants |
| `jparser_ffm_windows` | `ffm_windows_x64_release` | FFM and the host shared library |
| `jparser_ffm_linux` | `ffm_linux_x64_release` | Linux FFM shared library |
| `jparser_ffm_macos` | `ffm_macos_arm64_release`, `ffm_macos_x64_release` | Apple Silicon and Intel FFM shared libraries |
| `jparser_cpp_windows` | `cpp_windows_x64_release_static`, `cpp_windows_x64_release_shared` | jNative imports and both configured linkages |
| `jparser_cpp_linux` | `cpp_linux_x64_release_static`, `cpp_linux_x64_release_shared` | Linux static and shared SDKs |
| `jparser_cpp_macos` | `cpp_macos_arm64_release_static`, `cpp_macos_arm64_release_shared`, `cpp_macos_x64_release_static`, `cpp_macos_x64_release_shared` | Apple Silicon and Intel static and shared SDKs |
| `jparser_jni_android` | `jni_android_debug`, `jni_android_release` | JNI shared libraries |
| `jparser_cpp_android` | `cpp_android_release_static` | Android static SDKs |
| `jparser_cpp_ios` | `cpp_ios_release_static` | iPhone and simulator static SDKs |
| `jparser_web` | `web_wasm_release` | TeaVM adapter, native Wasm and its JavaScript glue |
| `jparser_cpp_web` | `cpp_web_release_static` | jNative imports and the static Emscripten SDK |

Mobile tasks cover all supported architectures. Add `-PandroidAbi=arm64-v8a` or `-PiosTarget=ios-simulator-arm64` to select one. These selectors also apply to generation.

Set `generateTask(true)` inside a binding block to add an optional `_generate` task for each platform in that block. It defaults to false. For example, `cpp_windows_x64_release_static_generate` writes sources, headers and CMake projects for the static SDK without compiling, packaging or building dependencies. The normal task still generates its inputs. See [exporting CMake projects](docs/architecture.md#exporting-cmake-projects).

```sh
./gradlew :build :gradle-plugin:verifyGradleLayout
./gradlew :verifyDesktopExamples
```

Generated Java goes into `src/main/java` in `lib/core` and the selected `lib/bindings/{jni,ffm,cpp,web}` modules. Edit the original inputs. Generation and cleanup preserve handwritten files. The Java launchers use `implementation(project(...))` for the binding and load its existing host native JAR. Run the matching builder after a clean or a native source change. The JNI and FFM `run` tasks compile Java as needed and never invoke CMake. A missing native JAR fails the launch. To build all examples, including SharedLib’s four libraries, use `./gradlew jni_windows_x64_release` or `./gradlew ffm_windows_x64_release`.

```sh
./gradlew :examples:TestLib:lib:builder:jni_windows_x64_release
./gradlew :examples:TestLib:app:platform:desktop:jni:run
./gradlew :examples:TestLib:lib:builder:ffm_windows_x64_release
./gradlew :examples:TestLib:app:platform:desktop:ffm:run
./gradlew :examples:TestLib:app:platform:desktop:cpp:runJNativeStatic
./gradlew :examples:TestLib:app:platform:desktop:cpp:runJNativeShared
```

### TestLib FFM variants and measurements

TestLib FFM follows the same rule. Build the desired native library, then launch the app.

```sh
./gradlew :examples:TestLib:lib:builder:ffm_windows_x64_debug
./gradlew :examples:TestLib:app:platform:desktop:ffm:run
./gradlew :examples:TestLib:lib:builder:ffm_windows_x64_release :examples:TestLib:lib:builder:jni_windows_x64_release
./gradlew :examples:TestLib:app:platform:desktop:ffm:run
./gradlew :examples:TestLib:app:platform:desktop:ffm:run --args="--benchmark all"
./gradlew :examples:TestLib:app:platform:desktop:jni:run --args="--benchmark all"
```

To record compiler and flags alongside the measurements, set `TESTLIB_NATIVE_BUILD` to the build description. Each launcher writes a CSV under its own `build/benchmarks`. Times and Java allocations are per batch. An allocation value of `-1` means unavailable. Repeat `startup` in fresh processes. The other individual scenarios are `throughput`, `enum`, `fps`, `buffers`, `strings`, and `callbacks`. The manual `fps-interactive` loop runs separately.

### Browser

Activate the Emscripten SDK before starting Gradle. The examples use `EMSDK` for the CMake toolchain and WebIDL Binder, and expect `python`, Node.js and Make on `PATH`. Use MinGW Make on Windows. Set `JPARSER_BROWSER` to a Chromium executable or run `./gradlew :gradle-plugin:installChromium`.

```sh
./gradlew web_wasm_release cpp_web_release_static :verifyWebIdl :verifyBrowserExamples
./gradlew :examples:TestLib:app:platform:web:cpp:checkGame
```

The [SharedLib browser example](examples/SharedLib/app/platform/web/js/build.gradle.kts) uses one Java adapter for two native builds. `wasm-standalone` keeps label isolated and `wasm-shared` lets it borrow the core heap. Both use `label.wasm` and the existing `main.js`. See [native packaging](docs/native-packaging.md) for the host contract.

In both configurations the [SharedLib Wasm GC launcher](examples/SharedLib/app/platform/web/wasm/src/main/java/demo/game/wasm/WasmMain.java) runs TeaVM and Emscripten on the same linear memory. Its browser checks pass a positioned direct `ByteBuffer` slice to the native writer and reader, grow memory and verify the same offset again. The JavaScript launcher checks native library sharing separately.

```shell
./gradlew :examples:SharedLib:app:platform:web:js:checkGame :examples:SharedLib:app:platform:web:js:checkSharedGame
./gradlew :examples:SharedLib:app:platform:web:wasm:checkGame :examples:SharedLib:app:platform:web:wasm:checkSharedGame
```

For interactive TeaVM runs, start `:examples:TestLib:app:platform:web:js:run` or `:examples:TestLib:app:platform:web:wasm:run` and open [localhost:8000](http://127.0.0.1:8000/). Both load the same native Wasm library and use [the app's browser entry point](examples/TestLib/app/core/src/main/resources). The browser checks exercise the Java app, a separate direct JavaScript call, and a missing-library failure. The C++ browser check serves the threaded executable with cross-origin isolation.

### Android

Use Android SDK 36 with platform tools, an NDK installation, Ninja and CMake 3.24 or newer on PATH. The jNative apps load the SDK headers and libraries through [CMAKE_PROJECT_TOP_LEVEL_INCLUDES](https://cmake.org/cmake/help/latest/variable/CMAKE_PROJECT_TOP_LEVEL_INCLUDES.html). If you use Ninja from the Android SDK, keep the newer CMake first on PATH.

Set `ANDROID_NDK_HOME` to the exact NDK directory containing `build/cmake/android.toolchain.cmake`. Set `ANDROID_HOME` or `ANDROID_SDK_ROOT` and select a running device with `ANDROID_SERIAL` when more than one is connected. Match `androidAbi` to the device. The default is `x86_64`.

```sh
./gradlew jni_android_release cpp_android_release_static :buildAndroidExamples -PandroidAbi=arm64-v8a
./gradlew jni_android_release cpp_android_release_static :verifyAndroidExamples -PandroidAbi=x86_64
```

The Android JNI apps accept `-PjniVariant=debug` or `-PjniVariant=release`. For example, `./gradlew :examples:TestLib:app:platform:android:jni:checkGame -PandroidAbi=x86_64 -PjniVariant=release` runs the Release native library in a debug APK.

The build checks the ELF architecture inside every JNI debug APK and statically linked C++ executable. Each ABI gets an Android product flavor such as `arm64_v8a`. Find its APK in `app/platform/android/jni/build/outputs/apk/<flavor>/debug` and its executable in `app/platform/android/cpp/build/<abi>/dist`. Verification installs the APKs, checks the current launch in logcat and runs the C++ programs through adb. The other selectable ABIs are `x86` and `armeabi-v7a`.

### iOS

On macOS with Xcode, boot an iPhone simulator. Set `SIMULATOR_UDID` to its identifier if necessary. Use `ios-simulator-arm64` on Apple Silicon or `ios-simulator-x86_64` on Intel.

```sh
./gradlew cpp_ios_release_static :verifyIosExamples -PiosTarget=ios-simulator-arm64
./gradlew cpp_ios_release_static :buildIosExamples -PiosTarget=ios-arm64
```

The simulator runs each C++ executable through `xcrun simctl spawn`. The device task links an unsigned executable against the iPhone SDK. Installing a signed app on a physical device is a separate step.

## Verify the checkout

The [plugin](gradle-plugin/build.gradle.kts) registers `com.github.xpenatan.jParser` for library builders. The unpublished [checks module](checks/build.gradle.kts) owns the test programs. `:gradle-plugin:check` enforces one `build.gradle.kts` per module, keeps scripts out of `src` and limits `gradle-plugin/src` to `main`.

A successful app prints `pass` after its checks finish. A failure reports `fail` or exits with an error. The [shared workflow](.github/workflows/build_and_upload.yml) runs all three examples with JNI Debug and Release, FFM and both C++ linkage modes on Windows, Linux and macOS.

| Task | What it checks |
| --- | --- |
| `:verifyExamples` | Desktop and browser launchers, Binder, classifiers and expected failure paths |
| `:gradle-plugin:verifyJniExamples -PjniVariant=debug` | Build debug, check each installed JAR and CMake configuration, then run all three desktop JNI apps. Use `-PjniVariant=release` for Release. |
| `:verifyWebIdl` | Emscripten WebIDL Binder generation and compilation, then direct Node assertions |
| `:gradle-plugin:verifyTargetSelection` | Build JNI, FFM, `web` and `cpp.web` individually and check cleanup when switching targets |
| `:gradle-plugin:verifyStandaloneBuilder` | Run standalone apps and compare Java and Gradle plans, sources and native archives |
| `:gradle-plugin:verifyPublishedTestLibWebCpp` | Link an independent jNative browser application against the staged C++ web SDK and run it in Chromium |
| `:gradle-plugin:verifyPrebuiltInputs` | Build and consume TestLib with a prebuilt engine |
| `:verifyJParser` | Full desktop and browser regression suite, including published consumers and combined native libraries |

Run the mobile tasks separately with the toolchain and device options above.

## Snapshots and releases

Run `./gradlew :prepareSnapshot` to stage the Maven artifacts locally in `build/snapshot-deploy`. The default version is the first seven characters of the Git commit followed by `-SNAPSHOT`. Local edits use the same version until the commit changes.

All three workflows call [Build and Upload](.github/workflows/build_and_upload.yml). The platform checks run in parallel without saving or restoring Gradle caches through GitHub Actions. Publication waits for every platform to pass.

| Runner | Checks |
| --- | --- |
| Linux | SDK build, Maven consumers, Linux desktop, WebIDL and browser apps in Chrome |
| Windows | Windows desktop and Android APKs and C++ executables for ARM64 and x86-64 |
| macOS desktop | Apple Silicon and Intel desktop checks on separate native runners |
| iOS | Dedicated Mac for simulator runs, simulator and device linking, and static SDK checks |

| Workflow | Trigger | Result |
| --- | --- | --- |
| [Build Snapshot](.github/workflows/snapshot.yml) | Push to `master` | Cancel any earlier snapshot run for the branch and publish the new commit's snapshot after validation. |
| [Pull Request](.github/workflows/pullrequest.yml) | Pull request targeting `master` | Run checks only. |
| [Dispatch Build](.github/workflows/dispatch_build.yml) | Manual run on `master` | Publish a snapshot by default. Enable `isRelease` to publish the `jParserRelease` version from [the version catalog](gradle/libs.versions.toml) and tag the commit after publication. |

See the [architecture and examples](docs/architecture.md) for the Java and Gradle APIs and [native packaging](docs/native-packaging.md) for the classifier JAR layouts.
