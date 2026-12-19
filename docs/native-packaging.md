# Java bindings and native distribution

The desktop JNI and FFM binding modules package the native library for the build host. A game can load those libraries individually or link a combined binary. A browser app can load a TeaVM binding or link the Emscripten static SDK in its jNative build. The Java Builder defines the archive layouts used by Gradle.

## Library modules and Maven JARs

Keep the existing short module names and the generated Java source in its owning module’s `src/main/java`. The table shows the release publications for TestLib (Maven group `example.testlib`). The builder can publish several native-only JARs, so adding another OS or architecture requires no additional Gradle project.

| Module | Maven artifact ID | Contents and use |
|---|---|---|
| `lib/core` | `core` | Portable Java API and discovery marker for the game core. |
| `lib/bindings/jni` | `testlib-jni` | Generated JNI Java classes shared by desktop and Android apps. |
| `lib/bindings/jni` (`desktopJar`) | `testlib-jni`, classifier `<platform>` | One host shared library for the loader. |
| `lib/bindings/jni` | `testlib-jni`, classifier `android-<abi>` | One Android shared library under `lib/<abi>/`. |
| `lib/bindings/ffm` (`desktopJar`) | `testlib-ffm`, classifier `<platform>` | One host shared library for the loader. |
| `lib/bindings/ffm` | `testlib-ffm` | Generated FFM Java bindings for games that supply a separate or combined native runtime. |
| `lib/bindings/cpp` (`staticSdkJar`) | `testlib-cpp`, classifier `<platform>-static` | Public and generated headers, static libraries, binding recipe and final-link settings. |
| `lib/bindings/cpp` (`sharedSdkJar`) | `testlib-cpp`, classifier `<platform>-shared` | One loadable shared library for the target. |
| `lib/bindings/cpp` | `testlib-cpp`, classifier `android-<abi>-static`, `ios-arm64-static` or `ios-simulator-<arch>-static` | Complete mobile SDK for one ABI. |
| `lib/bindings/cpp` (`webStaticJar`) | `testlib-cpp`, classifier `web-static` | Emscripten static SDK for jNative, with the C++ imports, recipe and link options. |
| `lib/bindings/cpp` | `testlib-cpp` | Generated jNative import classes and C++ import header. |
| `lib/bindings/teavm` | `testlib-web` | Optional Java adapter and target-specific registration scripts for TeaVM consumers. |
| `lib/builder` | `testlib-recipe`, `testlib-headers` | The recipe carries binding metadata and the generated C++ backend sources. The headers archive supplies the public native headers. |
| `lib/builder` | `testlib-native-<platform>-shared` | Full shared SDK with headers, link metadata, the shared library and its Windows import library where applicable. |
| `lib/builder` | `testlib-native-<platform>-static` | Native implementation and C ABI archives, generated JNI bridge source and export list, and link metadata for a desktop final link. |
| `lib/builder` | `testlib-native-web-static` | The same Emscripten static install used by the `web-static` classifier. |
| `lib/builder` | `<library>-native-web-js-static` | Unthreaded prerequisite SDK used by JavaScript libraries sharing memory. |
| `lib/builder` | `testlib-runtime-<platform>` | Class-free runtime JAR containing the library’s loadable desktop binary, any required upstream shared binaries and loader metadata. |
| `lib/bindings/teavm` (`jsJar`) | `testlib-web`, classifier `js` | Emscripten JavaScript. |
| `lib/bindings/teavm` (`wasmJar`) | `testlib-web`, classifier `wasm` | Emscripten JS glue and Wasm binary. |

For TestLib on Windows x64, the binding tasks read these files, relative to `examples/TestLib/lib/`.

| Binding | Native inputs |
|---|---|
| JNI and FFM | `builder/build/jParser/shared/bin/testlib.dll`. |
| Web JS | `bindings/teavm/build/emscripten/web_js/lib/testlib.js`. |
| Web Wasm | `bindings/teavm/build/emscripten/web_wasm/lib/testlib.js` and `testlib.wasm` in the same directory. |
| C++ | The installed contents of `builder/build/jParser/static/` for the static classifier, or `builder/build/jParser/shared/bin/testlib.dll` for the shared classifier. |

Each leaf uses `bindingArchives` to register a standard `Jar` task per SDK payload. `includeArchive` connects the SDK file inputs and manifest to that task. The plugin exposes the resulting classifier through a target attribute and a consumable configuration. [JNI script](../examples/TestLib/lib/bindings/jni/build.gradle.kts) · [FFM script](../examples/TestLib/lib/bindings/ffm/build.gradle.kts) · [Web script](../examples/TestLib/lib/bindings/teavm/build.gradle.kts) · [C++ script](../examples/TestLib/lib/bindings/cpp/build.gradle.kts)

The TeaVM binding builds each selected format in `build/emscripten/{web_js,web_wasm}/lib/` and puts the compiled files at the root of each classifier JAR. Both classified JARs belong to the same Maven publication. The launcher sets `nativeTarget.set("js")` or `nativeTarget.set("wasm")` inside `jParser` and declares an implementation dependency on `testlib-web`. The module name is `teavm` and the existing Maven artifact ID stays `testlib-web`. Gradle Module Metadata selects the same target for upstream libraries. Plain Maven consumers must request the classifier on each native dependency.

`<platform>` includes OS and architecture, for example `windows-x86_64`. The desktop JNI, FFM and shared C++ classifier JARs each contain the library once at the JAR root. The shared classifier records its target in the standard JAR manifest so the loader can select the correct architecture. For TestLib the file is `testlib.dll` on Windows, `libtestlib.so` on Linux and `libtestlib.dylib` on macOS. The JVM loader reads prerequisites from the Java binding and loads the shared binary by its platform filename. The builder’s `stageJni` and `stageFfm` tasks publish the JARs from the owning modules. Desktop debug runtime and SDK coordinates end in `-debug`.

The game core compiles against the portable API. At runtime, Gradle selects the JNI or FFM binding JAR and its host classifier, including the same target for each native prerequisite. The static SDK archives supply link inputs for combined builds.

When a binding imports a prebuilt shared library, Gradle also selects a `<target>-prebuilt` classifier containing that vendor binary. On desktop the loader extracts and loads the vendor binary before opening the binding. Plain Maven consumers request both classifiers. Java Builder callers can create the companion JAR with `artifacts.prebuiltRuntime(binary, platform).write(jar)`.

To publish a desktop release for several architectures, build each target on its own host. Collect the resulting classifier JARs on the publishing host and declare each additional archive in the owning binding module’s `build.gradle.kts`. For example, a Windows release build can include a JNI archive built on Linux ARM64.

```kotlin
val bindingTarget = Attribute.of("com.github.xpenatan.jparser.target", String::class.java)
configurations.consumable("linuxArm64Natives") {
    attributes.attribute(bindingTarget, "linux-aarch64")
    outgoing.artifact(file("release-inputs/testlib-jni-0.1.0-linux-aarch64.jar")) {
        classifier = "linux-aarch64"
    }
}
```

One publication then contains the shared Java binding and both OS/architecture variants. The same configuration works with FFM and the static or shared C++ binding classifiers.

For Android, supply one classified JAR per ABI. For example, `testlib-jni-0.1.0-android-arm64-v8a.jar` carries only `lib/arm64-v8a/libtestlib.so`. An Android app includes the binding and the classifiers for its supported ABIs. The Android Gradle plugin packages the native libraries in the APK, where the loader calls `System.loadLibrary("testlib")`. The plain Java Builder can package an existing install with `artifacts.nativePackage(LibraryBackend.JNI, NativeVariant.SHARED, install, "android-arm64-v8a")`. It reads `lib/libtestlib.so` from that install.

Mobile and C++ web tasks are available to project consumers when their targets are selected. To attach their optional classifiers to a Maven publication, pass a comma-separated list in `-PjParserPublishTargets`. Use an OS/ABI or an individual classifier. The following commands show separate build hosts. Android needs the NDK, iOS needs Xcode, and web needs Emscripten.

```sh
./gradlew :examples:TestLib:lib:builder:stageJni :examples:TestLib:lib:builder:stageCpp -PjParserPublishTargets=android-arm64-v8a
./gradlew :examples:TestLib:lib:builder:stageCpp "-PjParserPublishTargets=ios-arm64,ios-simulator-arm64,ios-simulator-x86_64"
./gradlew :examples:TestLib:lib:builder:stageCpp -PjParserPublishTargets=web-static
```

In a standalone C++ launcher, declare `implementation("example.testlib:testlib-cpp:0.1.0")` and set `jParser.nativeTarget`. The consumer plugin selects the corresponding static SDK using Gradle module metadata. Keep the `.module` file alongside the POM and JARs.

| Launcher | `nativeTarget` | Selected classifier |
| --- | --- | --- |
| [Android](../examples/TestLib/app/platform/android/cpp/build.gradle.kts) | `android-arm64-v8a` | `android-arm64-v8a-static` |
| [iOS](../examples/TestLib/app/platform/ios/cpp/build.gradle.kts) | `ios-simulator-arm64` | `ios-simulator-arm64-static` |
| [Web](../examples/TestLib/app/platform/web/cpp/build.gradle.kts) | `web` | `web-static` |

The SDK marks its native archives with `JParser-Classifier`. If a selection changes, regeneration removes obsolete classified JARs carrying that marker for this library and version. It leaves unmarked archives and handwritten Java files in place.

## Linking a C++ executable

The `<platform>-static` classifier preserves the native install layout. A game can extract each library into its own directory, add its `include/` to the compiler search path and link the archives under `lib/` and, when present, `implementation/`. The latter holds a separately compiled or prebuilt implementation. `sdk.properties` identifies the target, ABI, toolchain and main library. The JAR carries the producer's binding recipe and C++ backend Java sources for jNative. Link options, the JNI bridge and the export list support combined desktop shared libraries.

In a dedicated C++ launcher, declare each C++ binding with `implementation`. For a local TestLib use `implementation(project(":lib:bindings:cpp"))`. Gradle selects the target's static classifier and follows the bindings' transitive dependencies. The [TestLib launcher](../examples/TestLib/app/platform/desktop/cpp/build.gradle.kts) also demonstrates discovery through its app core's portable API dependency.

```kotlin
dependencies {
    implementation("example.shared:writer-cpp:0.1.0")
    implementation("example.shared:reader-cpp:0.1.0")
    implementation("example.shared:label-cpp:0.1.0")
}
```

Here `writer` and `reader` both require `corelib`. The game links four libraries, with one copy of corelib. To load `label` dynamically, set `jParser.libraryLinkage.put("label", "shared")`. Only the label shared library accompanies that executable. A plain Java build can pass its static classifier JARs to both `game.generateBindings(...)` and `game.prepareSdk(NativeVariant.STATIC, ...)`. [SharedLib launcher](../examples/SharedLib/app/platform/desktop/cpp/build.gradle.kts)

The app's [jNative build](../examples/TestLib/app/platform/desktop/cpp/src/main/java/demo/game/BuildTestLibApp.java) sets the main class and uses the [binding and SDK outputs](architecture.md#jnative) to link the executable. Its [distribution tasks](../examples/TestLib/app/platform/desktop/cpp/build.gradle.kts) sync the executable and the selected SDK's `runtime/` files. On Linux the app sets its runtime search path to `$ORIGIN` so it finds the shared libraries beside the executable after relocation.

Switching from a mixed link to all static removes old shared libraries from the distribution. The executable can still depend on the operating system and compiler runtime.

For a single Windows executable without Visual C++ runtime DLLs, build the native SDKs and the app with a matching static MSVC runtime. For example, put this line in a CMake toolchain file and set `CMAKE_TOOLCHAIN_FILE` to its absolute path before the first configure of both builds.

```cmake
set(CMAKE_MSVC_RUNTIME_LIBRARY "MultiThreaded$<$<CONFIG:Debug>:Debug>")
```

Run the app's `runJNativeStatic` task with that environment. If the app consumes prebuilt archives, those archives must already use a compatible runtime. TestLib built this way on Windows x64 imports only `KERNEL32.dll`.

## What the game chooses

In SharedLib, `writer` and `reader` operate on the same `State` owned by `corelib`. The fourth library, `label`, is independent. The game core uses the portable APIs. The desktop JNI and FFM launchers compile against their own adapter JARs. The handwritten browser launchers instantiate the native modules and call a fingerprint export on each library.

| Packaging mode | Game build consumes | Game distributes |
|---|---|---|
| **Per library** (default) | Published runtime JARs for the selected target and their native prerequisites | On Windows, `corelib.dll`, `writer.dll`, `reader.dll` and `label.dll`. Each can export its C ABI and JNI methods together. Extensions link to the shared core. Wasm supports host and side modules. Each JavaScript module has its own heap. |
| **Combined** (desktop only) | Recipes and compatible static SDKs for the full native dependency graph | One `game_native.dll`, `libgame_native.so` or `libgame_native.dylib` for the selected desktop target. |

A jParser desktop FFM launcher declares one binding dependency.

```kotlin
dependencies {
    implementation("example.testlib:testlib-ffm:0.1.0")
}
```

A desktop launcher sets `combinedBackend` to JNI or FFM and declares the matching binding. The plugin defaults `nativeTarget` to the host OS and CPU. Set it explicitly to select a published desktop classifier for distribution. Combined mode uses the unclassified Java binding with the game binary. [TestLib FFM launcher](../examples/TestLib/app/platform/desktop/ffm/build.gradle.kts)

A library author can publish either or both native forms. A Windows DLL import library refers to code in a separate DLL. If a requested bundle member supplies only a shared binary, dependency resolution reports the missing target-specific static SDK before the link. The game can choose per-library mode or supply a compatible source build. Ordinary system runtime dependencies remain valid.

## How the desktop game builds the combined binary

1. **Producer.** Record the logical library ID, version, ABI fingerprint, dependencies, target and toolchain compatibility in versioned link metadata. Identify the implementation archives, JNI bridge, and C and JNI exports. An extension publishes its own code and declares its core dependency.
2. **Game Builder.** Discover libraries through the existing core markers and recipes. Resolve the dependency graph, verify fingerprints and compatibility, and link each prerequisite once. Reject cycles, conflicting definitions, export collisions and incompatible native runtimes before the final link.
3. **Final link.** On desktop, include the C ABI and the selected JNI bridges. Explicitly retain entry points used only through FFM lookup or JNI resolution, including per-library fingerprint and error functions.
4. **Distribution.** Write a manifest mapping logical IDs and fingerprints to the physical payload. Package the manifest with the combined binary and its loader assets. Stage only the selected providers in the game distribution.

A Java build program resolves the game’s API classpath, recipes and static SDK JARs with its dependency manager. Pass the files to the game Builder. Generating the CMake project and compiling it are independent operations.

```java
var game = Builder.game(apiClasspath);
File project = game.generateCombinedCMake("game_native", LibraryBackend.JNI,
        recipeJars, staticSdkJars, new File("build/cmake/combined"));
File runtime = game.buildCombinedNatives(project, new File("build/native-work"),
        new File("build/libs/game-native-runtime.jar"));
```

Select `LibraryBackend.FFM` for a desktop C ABI runtime. A JNI bundle exports the C ABI as well. The final link compiles each JNI bridge with the C++ flags and preprocessor definitions recorded by its static SDK. The default physical name is `game_native` in the Gradle plugin.

```kotlin
plugins {
    application
    id("com.github.xpenatan.jParser.consumer")
}

jParser {
    combinedBackend.set(com.github.xpenatan.jparser.builder.tool.LibraryBackend.JNI)
    combinedOutputName.set("game_native")
    useCombinedRuntime.set(true)
}
```

The plugin resolves inputs through core markers, builds source projects when selected and delegates generation and compilation to the Java SDK. These SharedLib desktop tasks build and run a combined native library.

```powershell
.\gradlew.bat :examples:SharedLib:app:platform:desktop:jni:generateCombinedCMake
.\gradlew.bat :examples:SharedLib:app:platform:desktop:jni:assembleCombinedNatives
.\gradlew.bat :examples:SharedLib:app:platform:desktop:jni:runCombined
.\gradlew.bat :examples:SharedLib:app:platform:desktop:ffm:runCombined
```

The combined link requires CMake 3.24 or newer. A JNI bundle also requires JDK headers at link time. The generated configure and build presets are both named `library`. The plugin writes the runtime JAR to the launcher’s `build/libs/` directory. On Windows its native resource directory contains `game_native.dll` and a `.provider` file for each logical library.

For jNative, jParser prepares the generated imports, headers and library loader. The application links the native archives into its own executable or loads shared libraries through the platform linker.

## Runtime loading

The TeaVM launchers declare their binding with `implementation` and select the native format with `nativeTarget`. By default, `webApplication()` serves the launcher's `src/main/resources`. The JS and Wasm examples pass `app/core/src/main/resources` so both serve the same page alongside their compiled library files. [SharedLib JavaScript launcher](../examples/SharedLib/app/platform/web/js/build.gradle.kts)

The game core calls `JParserLibraryLoader.load("writer")` or `JParserLibraryLoader.loadAsync("writer", ready, failed)`. Existing callers can still use `WriterJni.open()` and `WriterFfm.open()`. The JVM loader uses the thread context class loader to find the binding metadata for `writer`. A host that runs games in isolated class loaders sets that context to the game's class loader before launch. Per-library mode loads prerequisites before the extension. In combined mode, `writer` and `corelib` map to the same physical file. Extract and load it once within the owning classloader and validate each logical library’s exported fingerprint. Fail clearly if two runtime manifests claim the same library in one launcher. [Current JVM loader](../jParser/loader/loader-core/src/main/java/com/github/xpenatan/jparser/loader/NativeLibraryLoader.java)

TeaVM loads the Java adapters and registration scripts under `META-INF/jparser/web/loaders/{js,wasm}/`. SharedLib’s Wasm launcher attaches the writer and reader side modules to the core. The JavaScript launcher resolves their shared dependencies in the same heap. The browser checks run the Java app and exercise the Emscripten factories separately with `?smoke`. The C++ launcher instead links its static Emscripten SDK with jNative and runs with cross-origin isolation. [SharedLib browser entry point](../examples/SharedLib/app/core/src/main/resources/main.js) · [Java adapter loader](../jParser/loader/loader-web/src/main/resources/com/github/xpenatan/jparser/loader/web/module-loader.js.in)

## Publishing and verification

Desktop consumers can depend directly on the host’s desktop JNI or FFM coordinate. Consumers using Java-only adapters can continue to supply a separate native runtime. Web consumers select the JS or Wasm runtime artifact.

```powershell
.\gradlew.bat :examples:TestLib:lib:builder:stageJni
.\gradlew.bat :examples:TestLib:lib:builder:stageFfm
.\gradlew.bat :examples:TestLib:lib:builder:stageWeb
.\gradlew.bat :examples:TestLib:lib:builder:stageWebJs
.\gradlew.bat :examples:TestLib:lib:builder:stageNativeStatic
.\gradlew.bat :examples:TestLib:lib:builder:stageNativeWebStatic
```

Run `:verifyExamples` for the per-library game paths, `:gradle-plugin:verifyCombinedNatives` for the combined desktop runs and `:gradle-plugin:verifyPublishedNativePackaging` for an independent game consuming staged Maven artifacts. The included-build check runs TestLib from source and inspects its installed application distribution. The browser checks load each native distribution and repeat the run with a missing payload to exercise error reporting. On desktop TestLib also exercises callbacks, exceptions and data transfer.
