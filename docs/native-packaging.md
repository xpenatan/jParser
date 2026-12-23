# Java bindings and native distribution

The library builder packages the host library for JNI and FFM. A game can load those libraries individually or link a combined binary. A browser app can load a TeaVM binding or link the Emscripten static SDK in its jNative build. The Java Builder defines the archive layouts used by Gradle.

## Library modules and Maven JARs

Use short module names and generate Java sources in each module’s `src/main/java`. The table shows the release publications for TestLib (Maven group `example.testlib`). The builder can publish several native-only JARs, so adding another OS or architecture requires no additional Gradle project.

| Module | Maven artifact ID | Contents and use |
|---|---|---|
| `lib/core` | `core` | Portable Java API and discovery marker for the game core. |
| `lib/bindings/jni` | `testlib-jni` | Generated JNI Java classes shared by desktop and Android apps. |
| `lib/bindings/jni` | `testlib-jni`, classifier `<platform>` | One host shared library for the loader. |
| `lib/bindings/jni` | `testlib-jni`, classifier `android-<abi>` | One Android shared library under `lib/<abi>/`. |
| `lib/bindings/jni` | `testlib-jni`, classifier `<platform>-debug` or `<platform>-release` | A named JNI build for the host or Android ABI, such as `windows-x86_64-debug` or `android-arm64-v8a-release`. |
| `lib/bindings/ffm` | `testlib-ffm`, classifier `<platform>` | One host shared library for the loader. |
| `lib/bindings/ffm` | `testlib-ffm` | Generated FFM Java bindings for games that supply a separate or combined native runtime. |
| `lib/bindings/cpp` | `testlib-cpp`, classifier `<platform>-static` | Public and generated headers, static libraries, binding recipe and final-link settings. |
| `lib/bindings/cpp` | `testlib-cpp`, classifier `<platform>-shared` | One loadable shared library for the target. |
| `lib/bindings/cpp` | `testlib-cpp`, classifier `android-<abi>-static`, `ios-arm64-static` or `ios-simulator-<arch>-static` | Complete mobile SDK for one ABI. |
| `lib/bindings/cpp` | `testlib-cpp`, classifier `web-static` | Emscripten static SDK for jNative, with the C++ imports, recipe and link options. |
| `lib/bindings/cpp` | `testlib-cpp` | Generated jNative import classes and C++ import header. |
| `lib/bindings/web` | `testlib-web` | Optional Java adapter and Wasm registration script for TeaVM consumers. |
| `lib/builder` | `testlib-recipe`, `testlib-headers` | The recipe carries binding metadata and the generated C++ backend sources. The headers archive supplies the public native headers. |
| `lib/builder` | `testlib-native-<platform>-shared` | Full shared SDK with headers, link metadata, the shared library and its Windows import library where applicable. |
| `lib/builder` | `testlib-native-<platform>-static` | Native implementation and C ABI archives, generated JNI bridge source and export list, and link metadata for a desktop final link. |
| `lib/builder` | `testlib-native-web-static` | The same Emscripten static install used by the `web-static` classifier. |
| `lib/builder` | `testlib-runtime-<platform>` | Class-free runtime JAR containing the library’s loadable desktop binary, any required upstream shared binaries and loader metadata. |
| `lib/bindings/web` | `testlib-web`, classifier `wasm-standalone` | Emscripten JS glue and Wasm binary. |

For TestLib on Windows x64, the builder reads these files relative to `examples/TestLib/lib/`.

| Binding | Native inputs |
|---|---|
| JNI release | `builder/build/jParser/jni-shared/bin/testlib.dll` |
| FFM release | `builder/build/jParser/ffm-shared/bin/testlib.dll` |
| JNI debug | `builder/build/jParser/jni_debug/shared/bin/testlib.dll` |
| Web Wasm | `bindings/web/build/emscripten/web_wasm/lib/testlib.js` and `testlib.wasm` in the same directory. |
| C++ | The installed contents of `builder/build/jParser/static/` for the static classifier, or `builder/build/jParser/shared/bin/testlib.dll` for the shared classifier. |

The [library builder](../examples/TestLib/lib/builder/build.gradle.kts) uses the Java SDK to plan native builds and supply manifest attributes. On Windows x64 its `jni_windows_x64_release`, `ffm_windows_x64_release`, `cpp_windows_x64_release_static`, `cpp_windows_x64_release_shared`, `web_wasm_release` and `cpp_web_release_static` tasks generate sources, compile and assemble the corresponding JARs. The [JNI](../examples/TestLib/lib/bindings/jni/build.gradle.kts), [FFM](../examples/TestLib/lib/bindings/ffm/build.gradle.kts), [C++](../examples/TestLib/lib/bindings/cpp/build.gradle.kts) and [web](../examples/TestLib/lib/bindings/web/build.gradle.kts) scripts apply `java-library` and declare standard `Jar` tasks with `from` and `archiveClassifier`. Local apps use the JARs in `bindings/<backend>/build/libs`.

The builder looks up the binding’s task by name, such as `jni_desktop_jar`, `jni_debug_desktop_jar` or `jni_android_arm64_v8a_jar`. It connects the matching compile task and publishes the JAR. A target without a matching task uses the SDK archive layout. For desktop JNI and FFM bindings with debug and release builds, Gradle keeps the two publication JARs in `build/classifiers`. Each successful desktop builder task copies its JAR to the same file in `build/libs`, such as `testlib-jni-0.1.0-windows-x86_64.jar`. Only that native file appears on the local app classpath. Plain `run` reuses it.

A [named build](architecture.md#native-build-settings) appends its snake_case name to the classifier. For example, `jni("fastMath")` produces `windows-x86_64-fast_math` on Windows x64. Use `primaryArtifact()` on one configuration per binding and target to publish the base classifier. The examples select release. The Java binding JAR stays the same.

The `web` binding keeps one Java adapter. Request `wasm-standalone` for an isolated runtime containing the JS factory and Wasm, or `wasm-shared` for an Emscripten host or side. A host contains its factory and Wasm. Sides contain only Wasm. Each logical library keeps its filename. Select one runtime per binding and one host for all sides. A plain Maven dependency must name its classifier explicitly.

A Gradle composite can use the same web dependencies as a published module. Map the module to its web binding project in `includeBuild` and keep the classifier selector. The binding's runtime variant exposes each native JAR as a secondary artifact set. A plain binding dependency brings in Java classes without scheduling either native build.

```kotlin
dependencies {
    implementation("example.shared:label-web:0.1.0")
    runtimeOnly("example.shared:label-web:0.1.0:wasm-standalone")
}
```

Use `wasm-shared` for Label when the application also supplies a shared host. Run `:gradle-plugin:verifySharedWebClassifiers` to check the three classpaths in SharedLib.

Use `web("release")` with `primaryArtifact()` for the normal standalone build. The [label builder](../examples/SharedLib/libD/builder/build.gradle.kts) adds `web("shared")` with `-sSIDE_MODULE=2` for an independent participant. A host exports `loadDynamicLibrary` and links with `-sMAIN_MODULE=1`. The package records that role in the JAR manifest because both roles have `dylink.0`. A library requiring a particular host also declares `webHost` and its native dependency. The packaging step checks section placement, classifier, factories and host requirements before replacing the application output.

Application tooling can pass the existing startup script as the third argument to `Builder.game(bindings).prepareWeb(runtimes, output, startup)`. The output contains that script with registrations prepended. The two-argument overload preserves the separate `jparser.js` entry point for older applications. Call `jpLoad()` from the application bootstrap, or pass the directory prefix to `jpLoad("scripts/")` for a subdirectory. Games using a framework can leave assembly and startup to its backend.

The main and its sides share one Emscripten heap. A standalone library has its own allocator. A Wasm GC application can use [the same linear memory](#wasm-gc-direct-buffers) as the shared main. A direct Java buffer can be passed as a typed view to browser APIs that accept one. Its numeric byte offset is meaningful only in the memory that owns the view. Never send that offset to an unrelated Wasm instance. For native-to-native calls, borrow a range from the owning library and keep it live through the call.

`<platform>` includes OS and architecture, for example `windows-x86_64`. The desktop JNI, FFM and shared C++ classifier JARs each contain the library once at the JAR root. The shared classifier records its target in the standard JAR manifest so the loader can select the correct architecture. For TestLib the file is `testlib.dll` on Windows, `libtestlib.so` on Linux and `libtestlib.dylib` on macOS. The JVM loader reads prerequisites from the Java binding and loads the shared binary by its platform filename. The builder’s `jni_stage` and `ffm_stage` tasks publish the JARs from the owning modules. Desktop debug runtime and SDK coordinates end in `-debug`.

The game core compiles against the portable API. At runtime, Gradle selects the JNI or FFM binding JAR and its host classifier, including the same target for each native prerequisite. The static SDK archives supply link inputs for combined builds.

When a binding imports a prebuilt shared library, Gradle also selects a `<target>-prebuilt` classifier containing that vendor binary. On desktop the loader extracts and loads the vendor binary before opening the binding. Plain Maven consumers request both classifiers. Java Builder callers can create the companion JAR with `artifacts.prebuiltRuntime(binary, platform).write(jar)`.

To publish a desktop release for several architectures, build each target on its own host. Collect the resulting classifier JARs on the publishing host and declare each additional archive in `lib/bindings/jni/build.gradle.kts`. For example, a Windows release build can include a JNI archive built on Linux ARM64.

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
./gradlew :examples:TestLib:lib:builder:jni_stage :examples:TestLib:lib:builder:cpp_stage -PjParserPublishTargets=android-arm64-v8a
./gradlew :examples:TestLib:lib:builder:cpp_stage "-PjParserPublishTargets=ios-arm64,ios-simulator-arm64,ios-simulator-x86_64"
./gradlew :examples:TestLib:lib:builder:cpp_stage -PjParserPublishTargets=web-static
```

For published C++ bindings, request the static SDK by setting the `com.github.xpenatan.jparser.target` string attribute to the classifier on the SDK configuration. Keep the Gradle `.module` file alongside the POM and JARs.

| Launcher | Target | Selected classifier |
| --- | --- | --- |
| [Android](../examples/TestLib/app/platform/android/cpp/build.gradle.kts) | `android-arm64-v8a` | `android-arm64-v8a-static` |
| [iOS](../examples/TestLib/app/platform/ios/cpp/build.gradle.kts) | `ios-simulator-arm64` | `ios-simulator-arm64-static` |
| [Web](../examples/TestLib/app/platform/web/cpp/build.gradle.kts) | `web` | `web-static` |

The SDK marks its native archives with `JParser-Classifier`. If a selection changes, regeneration removes obsolete classified JARs carrying that marker for this library and version. It leaves unmarked archives and handwritten Java files in place.

## Linking a C++ executable

The `<platform>-static` classifier preserves the native install layout. A game can extract each library into its own directory, add its `include/` to the compiler search path and link the archives under `lib/` and, when present, `implementation/`. The latter holds a separately compiled or prebuilt implementation. `sdk.properties` identifies the target, ABI, toolchain and main library. The JAR carries the producer's binding recipe and C++ backend Java sources for jNative. Link options, the JNI bridge and the export list support combined desktop shared libraries.

In a dedicated C++ launcher, declare each C++ binding with `implementation`. For a local TestLib use `implementation(project(":lib:bindings:cpp"))`. The example build requests the target’s static classifier and follows transitive dependencies. The [TestLib launcher](../examples/TestLib/app/platform/desktop/cpp/build.gradle.kts) uses the recipe and the shared SDK when building a dynamically linked application.

```kotlin
dependencies {
    implementation("example.shared:writer-cpp:0.1.0")
    implementation("example.shared:reader-cpp:0.1.0")
    implementation("example.shared:label-cpp:0.1.0")
}
```

Here `writer` and `reader` both require `corelib`. The game links four libraries, with one copy of corelib. The checkout requests shared linkage for `label` unless you pass `-PallStatic`. Only the label shared library accompanies that executable. A plain Java build can pass its static classifier JARs to both `game.generateBindings(...)` and `game.prepareSdk(NativeVariant.STATIC, ...)`. [SharedLib launcher](../examples/SharedLib/app/platform/desktop/cpp/build.gradle.kts)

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

A desktop FFM app can use a local binding with the standard Gradle `application` plugin.

```kotlin
dependencies {
    implementation(project(":examples:TestLib:lib:bindings:ffm"))
}
```

Build the native library explicitly with `:examples:TestLib:lib:builder:ffm_windows_x64_release`. The binding project supplies its Java JAR and the prebuilt host classifier to the runtime classpath. The same pattern works for JNI with `jni_windows_x64_release` and `:examples:TestLib:lib:bindings:jni`. [TestLib FFM launcher](../examples/TestLib/app/platform/desktop/ffm/build.gradle.kts)

A library author can publish either or both native forms. A Windows DLL import library refers to code in a separate DLL. If a requested bundle member supplies only a shared binary, dependency resolution reports the missing target-specific static SDK before the link. The game can choose per-library mode or supply a compatible source build. Ordinary system runtime dependencies remain valid.

## How the desktop game builds the combined binary

1. **Producer.** Record the logical library ID, version, ABI fingerprint, dependencies, target and toolchain compatibility in versioned link metadata. Identify the implementation archives, JNI bridge, and C and JNI exports. An extension publishes its own code and declares its core dependency.
2. **Game Builder.** Discover libraries through the existing core markers and recipes. Resolve the dependency graph, verify fingerprints and compatibility, and link each prerequisite once. Reject cycles, conflicting definitions, export collisions and incompatible native runtimes before the final link.
3. **Final link.** On desktop, include the C ABI and the selected JNI bridges. Explicitly retain entry points used only through FFM lookup or JNI resolution, including per-library fingerprint and error functions.
4. **Distribution.** Write a manifest mapping logical IDs and fingerprints to the physical payload. Package the manifest with the combined binary and its loader assets. Stage only the selected providers in the game distribution.

A Java build program resolves the game’s API classpath, recipes and static SDK JARs with its dependency manager. Pass the files to the game Builder. Generating the CMake project and compiling it are independent operations.

```java
var game = Builder.game(apiClasspath);
// Windows with MSVC. Match the selected static SDKs.
var options = new GameBuilder.CombinedOptions(
        "cmake_minimum_required(VERSION 3.24)\nproject(jparser_combined LANGUAGES C CXX)",
        Map.of("BUILD_SHARED_LIBS", "ON", "CMAKE_BUILD_TYPE", "Release", "CMAKE_MSVC_RUNTIME_LIBRARY", "MultiThreadedDLL"),
        "$<LINK_LIBRARY:WHOLE_ARCHIVE,@LIBRARY@>", "", true);
File project = game.generateCombinedCMake("game_native", LibraryBackend.JNI,
        recipeJars, staticSdkJars, new File("build/cmake/combined"), options);
File runtime = game.buildCombinedNatives(project, new File("build/native-work"),
        new File("build/libs/game-native-runtime.jar"));
```

Set the last argument to `false` to omit the Windows definition file. The symbol option can be `LINKER:-u,_@SYMBOL@` on Apple platforms or `LINKER:--undefined=@SYMBOL@` with GNU ld. An empty option adds no symbol flags. An empty library expression links each SDK by its CMake target name. The [Java check](../checks/src/main/sdk/demo/game/StandaloneAdapters.java) declares its choices for all three desktop hosts.

Select `LibraryBackend.FFM` for a desktop C ABI runtime. A JNI bundle exports the C ABI as well. The final link compiles each JNI bridge with the C++ flags recorded by its static SDK, including any explicit preprocessor flags.

The checkout tests combined linking separately through the Java SDK.

```powershell
.\gradlew.bat :gradle-plugin:verifyCombinedNatives
```

The combined link requires CMake 3.24 or newer. A JNI bundle also requires JDK headers at link time. The generated configure and build presets are both named `library`. The integration check writes the runtime JAR under `checks/build/native/combined/`. On Windows its native resource directory contains `game_native.dll` and a `.provider` file for each logical library.

For jNative, jParser prepares the generated imports, headers and library loader. The application links the native archives into its own executable or loads shared libraries through the platform linker.

## Runtime loading

The TeaVM launchers declare their binding with `implementation`. The checkout selects native Wasm. The examples use `app/core/src/main/resources` and expand the `app` property in the shared page to choose the JavaScript or Wasm GC application. [SharedLib JavaScript launcher](../examples/SharedLib/app/platform/web/js/build.gradle.kts)

The game core calls `JParserLibraryLoader.load("writer")` or `JParserLibraryLoader.loadAsync("writer", ready, failed)`. The JNI and FFM adapters also expose `WriterJni.open()` and `WriterFfm.open()`. The JVM loader uses the thread context class loader to find the binding metadata for `writer`. A host that runs games in isolated class loaders sets that context to the game's class loader before launch. Per-library mode loads prerequisites before the extension. In combined mode, `writer` and `corelib` map to the same physical file. Extract and load it once within the owning classloader and validate each logical library’s exported fingerprint. Fail clearly if two runtime manifests claim the same library in one launcher. [Current JVM loader](../jParser/loader/loader-core/src/main/java/com/github/xpenatan/jparser/loader/NativeLibraryLoader.java)

TeaVM loads the Java adapters and registration scripts under `META-INF/jparser/web/loaders/wasm/`. Both SharedLib launchers attach the writer and reader side modules to the core’s Wasm memory. The browser checks run the Java app and exercise the Emscripten factories separately with `?smoke`. The C++ launcher links its static Emscripten SDK with jNative and runs with cross-origin isolation. [SharedLib browser entry point](../examples/SharedLib/app/core/src/main/resources/main.js) · [Java adapter loader](../jParser/loader/loader-web/src/main/resources/com/github/xpenatan/jparser/loader/web/module-loader.js.in)

### Wasm GC direct buffers

The binding brings in `loader-web`. With stock gdx-teavm, use the same Java binding and select the native runtime with the `wasm-shared` or `wasm-standalone` classifier. The binding JAR includes a Java service registration and `META-INF/gdx-teavm.properties` so gdx-teavm stages the sibling classifier's assets in `scripts/`. Open the library through its usual asynchronous API. No jParser compiler plugin, direct game dependency or custom launcher is required.

The [module loader](../jParser/loader/loader-web/src/main/resources/com/github/xpenatan/jparser/loader/web/module-loader.js.in) uses the selected Wasm binary to distinguish standalone, side and host modules. A side needs a host. An optional side with no explicit host uses the active or declared web main. If it opens first without a declared main, the loader inspects candidate binaries and requires exactly one shared host. A standalone library keeps its own memory. For games assembled with `Builder.game(...).prepareWeb(...)`, the Builder selects the providers at packaging time. The [SharedLib launcher](../examples/SharedLib/app/core/src/main/resources/main.js) shows how to load the prepared scripts.

TeaVM Wasm GC starts first and owns the linear memory. The Builder links the shared main as a position-independent executable using wasm-ld and appends the [relocation code](../jParser/loader/loader-web/src/main/resources/com/github/xpenatan/jparser/loader/web/web-pie.js) to its existing Emscripten glue. The loader uses `dylink.0` to reserve aligned storage and table slots, provides the native stack and applies data relocations before constructors. Existing direct buffers stay in place. JavaScript targets have a separate native linear memory shared by the main and its sides.

The [heap bridge](../jParser/gen/gen-build/src/main/resources/com/github/xpenatan/jparser/web-heap.cpp) uses emmalloc with regions retained by the loader for the lifetime of the application. Freeing a block returns it to emmalloc for reuse. The loader refreshes Emscripten's typed arrays after growth. Rebuild shared runtimes and bindings together when upgrading. The linker response format, Emscripten runtime hooks and TeaVM's `env.memory` import are toolchain dependencies.

For a synchronous native call, [WebBuffers.address](../jParser/loader/loader-web/src/main/java/com/github/xpenatan/jparser/loader/web/WebBuffers.java) checks the actual library memory and returns the slice's byte offset plus its position. Zero means the buffer belongs to another heap. Keep the owner alive, pass the checked length, set the write flag for output and reacquire views after growth. Never retain or free this borrowed address.

## Publishing and verification

Desktop consumers can depend directly on the host’s desktop JNI or FFM coordinate. Consumers using Java-only adapters can continue to supply a separate native runtime. Web consumers choose a standalone or shared runtime per binding.

```powershell
.\gradlew.bat :examples:TestLib:lib:builder:jni_stage
.\gradlew.bat :examples:TestLib:lib:builder:ffm_stage
.\gradlew.bat :examples:TestLib:lib:builder:web_stage
.\gradlew.bat :examples:TestLib:lib:builder:cpp_stage_static
.\gradlew.bat :examples:TestLib:lib:builder:cpp_web_stage_static
```

Run `:verifyExamples` for the per-library game paths, `:gradle-plugin:verifyCombinedNatives` for the combined desktop runs and `:gradle-plugin:verifyPublishedNativePackaging` for an independent game consuming staged Maven artifacts. The included-build check runs TestLib from source and inspects its installed application distribution. The browser checks load each native distribution and repeat the run with a missing payload to exercise error reporting. On desktop TestLib also exercises callbacks, exceptions and data transfer.
