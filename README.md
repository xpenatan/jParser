# jParser

jParser generates Java bindings for C and C++ from [WebIDL](examples/TestLib/lib/builder/src/main/cpp/TestLib.idl), handwritten Java declarations, or both. The [Gradle plugin](examples/TestLib/lib/builder/build.gradle.kts) calls the same [Java Builder SDK](examples/TestLib/lib/builder/src/main/java/demo/testlib/build/BuildLib.java) you can run directly.

## Choose the library targets

Apply `com.github.xpenatan.jParser` in the library builder. The example below shows TestLib’s default targets. The [complete builder](examples/TestLib/lib/builder/build.gradle.kts) also declares named JNI builds, source paths, filters and an optional prebuilt engine.

```kotlin
jParser {
    shared {
        mavenGroup.set("example.testlib")
        libName.set("testlib")
        packageName.set("demo.testlib")
        facadeName.set("TestLib")
        idlFile.set(file("src/main/cpp/TestLib.idl"))
        nativeHeader.set("testlib/TestLib.hpp")
        cppStandard(20)
    }

    jni {
        windows {}
        linux {}
        macos {}
        android {}
    }
    ffm {
        windows {}
        linux {}
        macos {}
    }
    cpp {
        shared {
            staticLibrary()
            sharedLibrary()
        }
        windows {}
        linux {}
        macos {}
        android { staticLibrary() }
        ios { staticLibrary() }
        web { staticLibrary() }
    }
    web {}
}
```

An empty target block enables the target. Omit a target to skip it. `shared` sets defaults and enables nothing by itself. A local linkage choice replaces the inherited set, so these three C++ cross-compilation targets each produce just a static library. C++ defaults to static linking when neither scope specifies linkage.

`shared {}` supplies defaults. Each backend block adds its own build tasks. Use `./gradlew :examples:TestLib:lib:builder:tasks --group jParser` to list the host and web builds. Desktop compilation uses the host OS. Cross-compilers are needed only for tasks that build their targets.

`web {}` generates a Java browser binding backed by an Emscripten Wasm library. Add compiler and linker options directly in `web`. `cpp { web { staticLibrary() } }` supplies the static SDK for a jNative browser app. You can enable either path or both.

### Native debug symbols

JNI, FFM, C++ and web bindings inherit the toolchain’s build type, C++ standard and native debug settings unless you set them. For example, `jni { linux {} }` leaves all three choices to CMake and the compiler. Missing compiler tools and unsupported settings fail the build.

```kotlin
jParser {
    shared { debugSymbols(true) }
    jni {
        windows {}
        android { debugSymbols(false) }
    }
    cpp {
        shared { debugSymbols(false) }
        linux { debugSymbols(true) }
        ios {}
    }
    web { debugSymbols(false) }
}
```

Use `customDebugSymbols()` to cancel an inherited symbol setting and use your toolchain or explicit flags. See [native symbol settings and Java examples](docs/architecture.md#native-debug-symbols).

### Named builds

Repeat `jni`, `ffm`, `cpp` or `web` with a name to add independent build tasks. TestLib, ManualLib and all four SharedLib builders include these blocks alongside the default `jni { ... }`.

```kotlin
jni("debug") {
    cmake("-DCMAKE_BUILD_TYPE=Debug")
    windows {}
    linux {}
    macos {}
    android {}
}

jni("release") {
    cmake("-DCMAKE_BUILD_TYPE=Release")
    windows {}
    linux {}
    macos {}
    android {}
}
```

The name labels the tasks and native JARs. The `cmake` line selects the build type. Both builds share the same Java binding. Run the following commands from the checkout root to build both variants of every example library, then test each one in TestLib.

```sh
./gradlew jni_debug_build jni_release_build
./gradlew :examples:TestLib:app:platform:desktop:jni:run -PjniVariant=debug
./gradlew :examples:TestLib:app:platform:desktop:jni:run -PjniVariant=release
```

Replace `TestLib` with `ManualLib` or `SharedLib` to run those examples. Each launch uses the native JAR from the matching builder task. Omit `-PjniVariant` to use the unnamed JNI block.

See [native build settings](docs/architecture.md#native-build-settings) for platform overrides and the Java Builder API.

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

Use JDK 25 and the repository wrapper. On Windows use `.\gradlew.bat`. The published Builder SDK targets Java 17. Native builds use CMake and a C++ compiler. Use `cppStandard` if your library requires a particular standard. TestLib selects C++20 for `<=>`.

To build TestLib for desktop JNI, run one task from the checkout root.

```sh
./gradlew :examples:TestLib:lib:builder:jni_build
```

The builder generates the enabled sources, compiles the common API and JNI binding, and packages the host library. Find the Java JAR and the host classifier JAR under `examples/TestLib/lib/bindings/jni/build/libs`. The [builder](examples/TestLib/lib/builder/build.gradle.kts) owns generation and native compilation. The [JNI binding](examples/TestLib/lib/bindings/jni/build.gradle.kts) declares its classifier JARs and adds the selected host archive to `runtimeElements`. A desktop app needs only `implementation(project(":examples:TestLib:lib:bindings:jni"))` for the binding.

Choose a task under `lib → builder → Tasks → jParser`. Cross-compilation tasks appear under `jParser targets`.

| Builder task | Output |
| --- | --- |
| `jni_build` | JNI Java classes and default host shared library |
| `jni_debug_build` | JNI Java classes and host library built with CMake Debug |
| `jni_release_build` | JNI Java classes and host library built with CMake Release |
| `ffm_build` | FFM Java classes and host shared library |
| `cpp_build` | jNative imports and the configured host libraries |
| `web_build` | TeaVM Java adapter and native Wasm library with its glue |
| `cpp_web_build` | jNative imports and the static Emscripten SDK |
| `jni_android_arm64_v8a_build` | JNI Java classes and the Android ARM64 shared library |

```sh
./gradlew :build :gradle-plugin:verifyGradleLayout
./gradlew :verifyDesktopExamples
```

Generated Java goes into `src/main/java` in `lib/core` and the selected `lib/bindings/{jni,ffm,cpp,web}` modules. Edit the original inputs. Generation and cleanup preserve handwritten files. The Java launchers use `implementation(project(...))` for the binding and load its existing host native JAR. Run the matching builder after a clean or a native source change. The JNI and FFM `run` tasks compile Java as needed and never invoke CMake. A missing native JAR fails the launch. To build all examples, including SharedLib’s four libraries, use `./gradlew jni_build` or `./gradlew ffm_build`.

```sh
./gradlew :examples:TestLib:lib:builder:jni_build
./gradlew :examples:TestLib:app:platform:desktop:jni:run
./gradlew :examples:TestLib:lib:builder:ffm_build
./gradlew :examples:TestLib:app:platform:desktop:ffm:run
./gradlew :examples:TestLib:app:platform:desktop:cpp:runJNativeStatic
./gradlew :examples:TestLib:app:platform:desktop:cpp:runJNativeShared
```

### Browser

Activate the Emscripten SDK with its WebIDL Binder, Python, Node.js and Make. Use MinGW Make on Windows. Set `JPARSER_BROWSER` to a Chromium executable or run `./gradlew :gradle-plugin:installChromium`.

```sh
./gradlew :verifyWebIdl :verifyBrowserExamples
./gradlew :examples:TestLib:app:platform:web:cpp:checkGame
```

For interactive TeaVM runs, start `:examples:TestLib:app:platform:web:js:run` or `:examples:TestLib:app:platform:web:wasm:run` and open [localhost:8000](http://127.0.0.1:8000/). Both load the same native Wasm library and use [the app's browser entry point](examples/TestLib/app/core/src/main/resources). The browser checks exercise the Java app, a separate direct JavaScript call, and a missing-library failure. The C++ browser check serves the threaded executable with cross-origin isolation.

### Android

Use Android SDK 36 with platform tools and an NDK installation. Set `ANDROID_HOME` or `ANDROID_SDK_ROOT` and select a running device with `ANDROID_SERIAL` when more than one is connected. Match `androidAbi` to the device. The default is `x86_64`.

```sh
./gradlew :buildAndroidExamples -PandroidAbi=arm64-v8a
./gradlew :verifyAndroidExamples -PandroidAbi=x86_64
```

The Android JNI apps also accept `-PjniVariant=debug` or `-PjniVariant=release`. For example, `./gradlew :examples:TestLib:app:platform:android:jni:checkGame -PandroidAbi=x86_64 -PjniVariant=release` runs the Release native library in a debug APK.

The build checks the ELF architecture inside every JNI debug APK and statically linked C++ executable. Each ABI gets an Android product flavor such as `arm64_v8a`. Find its APK in `app/platform/android/jni/build/outputs/apk/<flavor>/debug` and its executable in `app/platform/android/cpp/build/<abi>/dist`. Verification installs the APKs, checks the current launch in logcat and runs the C++ programs through adb. The other selectable ABIs are `x86` and `armeabi-v7a`.

### iOS

On macOS with Xcode, boot an iPhone simulator. Set `SIMULATOR_UDID` to its identifier if necessary. Use `ios-simulator-arm64` on Apple Silicon or `ios-simulator-x86_64` on Intel.

```sh
./gradlew :verifyIosExamples -PiosTarget=ios-simulator-arm64
./gradlew :buildIosExamples -PiosTarget=ios-arm64
```

The simulator runs each C++ executable through `xcrun simctl spawn`. The device task links an unsigned executable against the iPhone SDK. Installing a signed app on a physical device is a separate step.

## Verify the checkout

The [plugin](gradle-plugin/build.gradle.kts) registers `com.github.xpenatan.jParser` for library builders. The unpublished [checks module](checks/build.gradle.kts) owns the test programs. `:gradle-plugin:check` enforces one `build.gradle.kts` per module, keeps scripts out of `src` and limits `gradle-plugin/src` to `main`.

A successful app prints `pass` after its checks finish. A failure reports `fail` or exits with an error. The [shared workflow](.github/workflows/build_and_upload.yml) runs all three examples with JNI Debug and Release, default JNI, FFM and both C++ linkage modes on Windows, Linux and macOS.

| Task | What it checks |
| --- | --- |
| `:verifyExamples` | Desktop and browser launchers, Binder, classifiers and expected failure paths |
| `:gradle-plugin:verifyJniExamples -PjniVariant=debug` | Check each selected native JAR and CMake configuration, then run all three desktop JNI apps. Use `-PjniVariant=release` for Release. |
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
