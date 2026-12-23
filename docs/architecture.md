# jParser architecture

A library author describes the native API in WebIDL, in Java methods under `base`, or in both. The library’s `Builder` reads those sources and generates the Java API, JNI and FFM bindings for the JVM, the optional Java web binding and the C++ bindings for jNative. A Java program can call the SDK directly. The jParser Gradle plugin calls that SDK. A jNative game uses the library-generated imports and a loader for its final set of linked libraries.

## Contents

1. [Tool, library and game projects](#project-structures)
   - [Tool module responsibilities](#tool-module-responsibilities)
   - [Builder SDK](#builder-sdk)
   - [Gradle integration](#gradle-integration)
   - [Library modules](#the-testlib-library) and [game modules](#the-example-game)
   - [Example libraries](#example-libraries)
2. [TestLib from C++ to Java](#testlib-from-c-to-java)
3. [Build and run commands](#build-and-run-commands)
4. [Binding](#binding)
5. [JNI, FFM, TeaVM web and jNative](#how-each-target-calls-native-code)
6. [Source builds and prebuilt libraries](#source-builds-and-prebuilt-libraries)
7. [Native libraries that depend on other libraries](#native-libraries-that-depend-on-other-libraries)
   - [Java bindings and native distribution](native-packaging.md)
8. [Ownership and compatibility](#ownership-and-compatibility)
9. [External library use cases](#external-library-use-cases)

## Project structures

### jParser repository

```text
jParser/
  settings.gradle.kts            includes tooling, libraries, game cores and launchers
  build.gradle.kts               EasyPublishing modules, versions and POM metadata
  gradlew, gradlew.bat, gradle/   wrapper, version catalog and checkout conventions
  buildSrc/build.gradle.kts      compiles the checkout’s plugins for use by the examples
  jParser/
    api/api-core/                host platform identity
    gen/gen-idl/                 WebIDL and base Java readers, library definition and recipe
    gen/gen-core/                common Java API, C ABI and binding validation
    gen/gen-jni/                 Java declarations and C++ JNI entry points
    gen/gen-ffm/                 Java downcalls to the C ABI
    gen/gen-web/                 TeaVM bindings and JavaScript loader
    gen/gen-jnative/             Java imports and per-library native bridge
    gen/gen-build/               CMake, Emscripten and native SDK packaging
    gen/gen-build-tool/          public Builder SDK for library and game builds
    loader/loader-core/          extracts and loads native dependencies in order
    loader/loader-web/           browser loader for Emscripten modules and their dependencies
    runtime/core/                JVM entry points used by generated code
  gradle-plugin/
    src/main/kotlin/             library builder and game integration
    src/main/resources/          plugin version metadata
  checks/
    src/main/                    Android, browser, C ABI, WebIDL and staged Java SDK checks
  examples/
    TestLib/                     WebIDL types, calls and lifetime scenarios
    SharedLib/                   native extensions sharing one core library
    ManualLib/                   handwritten binding headings without WebIDL
```

The root settings register the tools and three examples in one build. Below the checkout root, only leaf modules have build scripts. For example, `examples/SharedLib/libB/builder/build.gradle.kts` configures the writer bindings, and `examples/SharedLib/app/platform/desktop/jni/build.gradle.kts` runs the JNI game. [Root settings](../settings.gradle.kts)

### Tool module responsibilities

The paths below are relative to the inner `jParser/` directory. A **recipe** describes a library’s Java signatures, native symbols, dependencies and custom binding bodies. A **native SDK** supplies headers, a static or shared library, and the information needed to link it.

| Module | Responsibility | Who uses it |
|---|---|---|
| `api/api-core` | Identifies the host OS and CPU, such as `windows-x86_64`. | The native build selects an SDK for that host. The JVM loader selects the corresponding binaries. |
| `gen/gen-idl` | Parses WebIDL into Java model classes, matches their members with optional base Java bindings, and resolves native symbols into the recipe. | The library builder reads these inputs before generating any target. |
| `gen/gen-core` | Generates the portable Java API and the C-callable interface to the native library. Defines the target generator interface and the heading checks. | The library builder produces the API and native interface. The target generators share its generation and verification code. |
| `gen/gen-jni` | Emits the Java JNI adapter and its C++ entry points. | The library build compiles both parts for the JVM JNI launcher. |
| `gen/gen-ffm` | Emits the Java Foreign Function & Memory adapter and downcall signatures for exported functions. | The generated FFM binding loads its selected native runtime and calls the C ABI. |
| `gen/gen-web` | Emits a TeaVM Java adapter with JavaScript calls and a loader for that library. | The library builder can publish this optional Java adapter. The builder packages the loader and Emscripten outputs in the web runtime JAR. |
| `gen/gen-jnative` | Emits a Java adapter with `@NativeImport` methods and the C/C++ header those methods require. | The library builder includes these sources in the recipe archive. The jNative compiler uses it when translating the game. |
| `gen/gen-build` | Provides CMake and Emscripten build support, imports prebuilt binaries, and packages or unpacks native SDKs. | The library’s native build creates SDKs. The game’s SDK preparation task arranges headers and binaries for linking. |
| `gen/gen-build-tool` | Owns the public `Builder` API. Coordinates all four generators, native library builds, artifact layouts, SDK checks and link inputs. | Java build programs and the Gradle plugin call this SDK. |
| `loader/loader-core` | Resolves logical library names for JNI and FFM, extracts native binaries from resources and loads prerequisites before dependants. | The JVM runtime calls it when a JNI or FFM adapter opens a library. |
| `loader/loader-web` | Implements the common loader on TeaVM and provides the JavaScript template for opening Emscripten modules, checking their ABI and attaching Wasm extensions to their host. | `gen-web` fills in the template at build time. The resulting loader runs in the browser. |
| `runtime/core` | Publishes the `jvm` artifact with `NativeLibraries.load()` and `NativeLibraries.platform()`. | Generated JVM adapters call these entry points. The runtime delegates loading to `loader-core` and host identification to `api-core`. |

For TestLib, the library build runs `gen-idl` and `gen-core` before its four target generators. A jNative game resolves the API and recipe and assembles the per-library imports. [Library generation task](../gradle-plugin/src/main/kotlin/com/github/xpenatan/jparser/gradle/GenerateBindings.kt) · [C++ launcher](../examples/TestLib/app/platform/desktop/cpp/build.gradle.kts) · [Declaration matching](../jParser/gen/gen-idl/src/main/java/com/github/xpenatan/jparser/model/BindingDeclarations.java) · [Heading checks](../jParser/gen/gen-core/src/main/java/com/github/xpenatan/jparser/generator/verification)

### WebIDL model

`IdlParser.parse(path)` returns an `IdlFile`. Its `classes()` and `enums()` expose the declarations as written. Each `IdlClass` exposes `constructors()`, `methods()`, and `attributes()`. Use `members()` to visit all three in source order. Parameters retain their WebIDL type, optionality and extended attributes. A JSImplementation callback interface and a projected transfer interface retain their own members. [Parser](../jParser/gen/gen-idl/src/main/java/com/github/xpenatan/jparser/idl/IdlParser.java) · [Java model classes](../jParser/gen/gen-idl/src/main/java/com/github/xpenatan/jparser/idl/model)

For example, TestLib's `SampleValue.number` is one `IdlAttribute`, and its named constructor is one `IdlConstructor` with an optional second parameter. During binding resolution the attribute produces getter and setter operations and the constructor produces two callable signatures. The core and platform generators consume the resulting recipe. Emscripten receives the authored source plus the selected SDK interface declarations. [TestLib WebIDL](../examples/TestLib/lib/builder/src/main/cpp/TestLib.idl) · [Binding resolution](../jParser/gen/gen-idl/src/main/java/com/github/xpenatan/jparser/model/IdlBindings.java)

### Builder SDK

All generator modules, including `gen-build` and `gen-build-tool`, are implemented in Java. The example build programs, games and launchers are also Java. Kotlin is used for the Gradle scripts and plugin implementation. A Java application can use the Builder SDK without the Gradle plugin or Kotlin runtime.

Use `com.github.xpenatan.jParser:gen-build-tool:<commit>-SNAPSHOT` on the classpath of the program that builds the library or game. The SDK runs on Java 17 or later. Compiling a generated FFM adapter requires JDK 22 or later. CMake and a host compiler build native variants. The web variant also uses Emscripten. [SDK module](../jParser/gen/gen-build-tool/build.gradle.kts)

**Library author.** Run [TestLib's Java builder](../examples/TestLib/lib/builder/src/main/java/demo/testlib/build/BuildLib.java) from `lib/builder`. Use `null` for `engine` to build from source, or supply an installation with `include/`, `lib/` and, on Windows, `bin/`. Paths resolve against the builder directory. Handwritten Java input defaults to `../base/src/main/java`.

```java
File engine = null;
var library = Builder.library(new File("."), "testlib", "demo.testlib", "testlib/TestLib.hpp")
        .publication("example.testlib", "core", "0.1.0");

String webGenerator = Builder.hostPlatform().startsWith("windows-") ? "MinGW Makefiles" : "Unix Makefiles";

library.shared(s -> {
    s.facadeName("TestLib");
    s.idlFile(new File("src/main/cpp/TestLib.idl"));
    s.prebuiltSdk(engine, "testlib_engine");
    // The Builder defaults to C++17. TestLib needs C++20 for <=>.
    s.cmake("-DCMAKE_CXX_STANDARD=20", "-DCMAKE_CXX_STANDARD_REQUIRED=ON", "-DCMAKE_POSITION_INDEPENDENT_CODE=ON");
    s.cppSource(new File("src/main/cpp/source/TestLib"));
    s.addCppSource(new File("src/main/cpp/source/extensions"));
    s.cppInclude("src/**", "validation/**/*.cpp", "validation/**/*.cc");
    s.cppExclude("**/benchmarks/**");
    s.cppFlags("-DTESTLIB_ENABLE_VALIDATION=1");

    // Find the optional prebuilt engine beside the binding.
    s.linux(t -> t.cmake("-DCMAKE_INSTALL_RPATH=$ORIGIN"));
    s.macos(t -> t.cmake("-DCMAKE_INSTALL_RPATH=@loader_path"));
    s.android(t -> {
        t.architectures("arm64-v8a", "armeabi-v7a", "x86", "x86_64");
        t.androidNdkToolchain();
        t.cmake("-G", "Ninja");
        t.cmake("-DANDROID_ABI=@ARCH@", "-DANDROID_PLATFORM=android-26");
    });
    s.web(t -> {
        t.emscriptenToolchain();
        t.webIdlBinder("python"); // Optional compatibility check.
        t.cmake("-G", webGenerator);
    });
});

library.jni("debug", jni -> {
    jni.generateTask(true);
    jni.cmake("-DCMAKE_BUILD_TYPE=Debug", "-DBUILD_SHARED_LIBS=ON");
    jni.windows();
    jni.linux();
    jni.macos();
    jni.android();
});

library.jni("release", jni -> {
    jni.primaryArtifact();
    jni.cmake("-DCMAKE_BUILD_TYPE=Release", "-DBUILD_SHARED_LIBS=ON");
    jni.windows();
    jni.linux();
    jni.macos();
    jni.android();
});

library.ffm("release", ffm -> {
    ffm.primaryArtifact();
    ffm.cmake("-DCMAKE_BUILD_TYPE=Release", "-DBUILD_SHARED_LIBS=ON");
    ffm.windows();
    ffm.linux();
    ffm.macos();
});

library.cpp("release_shared", cpp -> {
    cpp.primaryArtifact();
    cpp.generateTask(true);
    cpp.cmake("-DCMAKE_BUILD_TYPE=Release", "-DBUILD_SHARED_LIBS=ON");
    cpp.windows();
    cpp.linux();
    cpp.macos();
});

library.cpp("release_static", cpp -> {
    cpp.primaryArtifact();
    cpp.generateTask(true);
    cpp.cmake("-DCMAKE_BUILD_TYPE=Release", "-DBUILD_SHARED_LIBS=OFF");
    cpp.windows(t -> t.includeBridge(LibraryBackend.JNI, LibraryBackend.FFM));
    cpp.linux(t -> t.includeBridge(LibraryBackend.JNI, LibraryBackend.FFM));
    cpp.macos(t -> t.includeBridge(LibraryBackend.JNI, LibraryBackend.FFM));
    cpp.android();
    cpp.ios(t -> {
        t.cmake("-DCMAKE_SYSTEM_NAME=iOS");
        t.architecture("arm64", "-DCMAKE_OSX_ARCHITECTURES=arm64", "-DCMAKE_OSX_SYSROOT=iphoneos");
        t.architecture("simulator-arm64", "-DCMAKE_OSX_ARCHITECTURES=arm64", "-DCMAKE_OSX_SYSROOT=iphonesimulator");
        t.architecture("simulator-x86_64", "-DCMAKE_OSX_ARCHITECTURES=x86_64", "-DCMAKE_OSX_SYSROOT=iphonesimulator");
        t.cmake("-G", "Unix Makefiles");
        t.cmake("-DCMAKE_OSX_DEPLOYMENT_TARGET=15.0", "-DCMAKE_XCODE_ATTRIBUTE_CODE_SIGNING_ALLOWED=NO");
    });
    cpp.web(t -> {
        t.cFlags("-pthread");
        t.cppFlags("-pthread", "-fwasm-exceptions", "-sWASM_LEGACY_EXCEPTIONS=0");
        t.linkerFlags("-pthread", "-fwasm-exceptions", "-sWASM_LEGACY_EXCEPTIONS=0");
        t.cppFlags("-Wall");
    });
});

library.web("release", web -> {
    web.primaryArtifact();
    web.generateTask(true);
    web.cmake("-DCMAKE_BUILD_TYPE=Release");
    web.cppFlags("-fexceptions");
    web.linkerFlags("-fexceptions", "--no-entry");
    web.linkerFlags("-sEXPORTED_FUNCTIONS=@JP_WEB_EXPORTS@");
    web.linkerFlags("-sMODULARIZE=1", "-sEXPORT_NAME=jp_testlib");
    web.linkerFlags("-sALLOW_MEMORY_GROWTH=1", "-sALLOW_TABLE_GROWTH=1");
    web.linkerFlags("-sEXPORTED_RUNTIME_METHODS=HEAP8,UTF8ToString,addFunction,removeFunction");
    web.cppFlags("-Wall");
    web.linkerFlags("-sASSERTIONS=1");
});

var plan = library.buildDirectory(new File("build/standalone")).plan();
var target = plan.require(LibraryBackend.CPP, "release_static", Builder.hostPlatform().split("-")[0], NativeVariant.STATIC);
File generated = plan.generateBindings();
File installed = plan.buildNative(target, generated, List.of());
LibraryArtifacts artifacts = plan.artifacts();
String classifier = LibraryBackend.CPP.nativeClassifier(NativeVariant.STATIC, Builder.hostPlatform());
plan.nativeArchive(target, installed)
        .write(new File("build/standalone/testlib-cpp-0.1.0-" + classifier + ".jar"));
```

[LibraryPlan](../jParser/gen/gen-build-tool/src/main/java/com/github/xpenatan/jparser/builder/LibraryPlan.java) separates selection from execution. `plan.targets()` contains 21 selections across 14 backend and platform combinations. Each of the four JNI platforms has a Debug and a Release selection. `plan.requests()` expands them into host, mobile and Emscripten builds. Every configuration has its own working and installation directories. `plan.describe()` lists the inputs, target choices and output classifiers without invoking a compiler.

Call `plan.request(target, "arm64-v8a")` for an Android target or `plan.request(target, "simulator-arm64")` for an iOS simulator target. Pass that request, the generated directory and resolved prerequisites to `plan.buildNative(...)`. Multiple requests can reuse one generation. `plan.payloads(backend)` describes the classifier JARs. `artifacts.sources(backend)` packages the generated sources. `LibraryBindings.verify(generated, sourceJars)` checks their binding headings.

The following convenience operations apply when a variant identifies a single native build. Use `library` from the preceding example.

| Library output | Direct SDK call |
|---|---|
| Configured CMake project for a native variant | `library.generateCMake(NativeVariant.STATIC)` writes the bindings and returns the CMake source directory. An overload accepts dependency SDK archives. |
| JNI or FFM adapter | Compile the Java bindings with `compileAdapter(...)` and package their classes with `adapter(backend, classes)`. Build the host library with `NativeVariant.SHARED`. Write `nativePackage(backend, NativeVariant.SHARED, installed)` to the JAR named with `backend.nativeClassifier(NativeVariant.SHARED, platform)`. |
| Web Java adapter | Compile `LibraryBackend.WEB` with `loader-web` and TeaVM JSO. Package its Wasm loader with the classes. `NativeVariant.WEB` supplies the Wasm binary and any required JS glue. |
| jNative library inputs | Supply the portable API and the target’s C++ static classifier for a static executable. The classifier provides both the recipe and the native link inputs. Shared builds use the recipe and full shared SDK. For a native prerequisite, declare `nativeDependency(...)` and pass its resolved SDK archives to `buildNative(variant, dependencies)`. For `WEB`, pass its headers archives. |
| Upstream prebuilt | Register `prebuilt(platform, variant, binary, headers, importLibrary)` on the Builder before building. The Windows shared variant can take an import library alongside the DLL. |

For a plain Java game, compile the game core against the library API and `com.github.xpenatan.jParser:loader-core`. At runtime, JNI and FFM use the loader supplied with `jvm`, TeaVM uses `loader-web`, and jNative uses the loader generated for the game's linked libraries. The Gradle plugins wire these dependencies automatically.

**Game author.** Start with the resolved portable API classpath. `Builder.game(apiClasspath).libraries()` reads its markers. Each reference supplies `getRecipeCoordinate()` and `sdkCoordinate(variant)` for the project's dependency manager to resolve. The game Builder checks recipe signatures and orders native prerequisites. The game uses the resulting Java adapter and C/C++ import headers when compiling with jNative.

```java
GameBuilder game = Builder.game(apiClasspath);
File bindings = game.generateBindings(recipeJars, new File(build, "bindings"));
File sdk = game.prepareSdk(NativeVariant.STATIC, nativeSdkJars, bindings, new File(build, "sdk"));

List<File> runtime = new ArrayList<>(jNativeInteropClasspath);
File classes = JavaCompilation.compile(List.of(gameSource, new File(bindings, "java")),
        runtime, new File(build, "classes"), 17);
runtime.add(classes);
```

The app's build program depends on `com.github.xpenatan.jNative:jnative-core`. Its translation classpath contains the compiled game, the generated adapter and `jnative-interop`. These are the essential calls in the app's jNative build.

```java
var app = NativeBuilder.create()
        .mainClass("demo.game.CppMain")
        .classpath(runtime.stream().map(File::toPath).toList())
        .buildRoot(build.toPath().resolve("jnative"))
        .buildType(BuildType.RELEASE)
        .generator(Files.readString(sdk.toPath().resolve("generator.txt")).trim())
        .cmakeDefine("CMAKE_PROJECT_TOP_LEVEL_INCLUDES",
                new File(sdk, "jparser.cmake").getAbsolutePath().replace('\\', '/'));
try (var headers = Files.list(bindings.toPath().resolve("native"))) {
    headers.sorted().forEach(app::nativeFile);
}
Files.readAllLines(bindings.toPath().resolve("exports.txt")).forEach(app::exportClass);
Path executable = app.build().artifact().path();
```

The [app build](../examples/TestLib/app/platform/desktop/cpp/src/main/java/demo/game/BuildTestLibApp.java) also supplies its toolchain flags and shared runtime directory. The [standalone Java check](../checks/src/main/sdk/demo/game/StandaloneGame.java) uses the same build with the [Builder SDK](../jParser/gen/gen-build-tool/src/main/java/com/github/xpenatan/jparser/builder/game/GameBuilder.java) outside Gradle.

### Gradle integration

| Project | What it owns and who uses it |
|---|---|
| `gradle-plugin` | Adapts the Builder SDK to Gradle. The library plugin maps its Kotlin DSL to `Builder`, declares task inputs and outputs, wires Java source sets and publishes Maven variants. |
| `buildSrc` | Compiles the plugin and tool sources for checkout builds, configures the published SDK modules and registers integration tasks. |
| [checks](../checks/build.gradle.kts) | Hosts the Java consumers and native and browser probes. This module stays local. Its SDK consumer compiles against the staged SDK on a separate classpath. |
| Root project | Configures EasyPublishing and exposes the checkout-wide build and verification commands. The Gradle plugin integration suite connects example Maven coordinates to the local projects. |
| `examples` and each example root | Group the library modules and game launchers. Each builder declares its Maven group. Each launcher owns the task that runs that platform. |

[The plugin build](../gradle-plugin/build.gradle.kts) registers `com.github.xpenatan.jParser` with a Kotlin [plugin implementation](../gradle-plugin/src/main/kotlin/com/github/xpenatan/jparser/gradle/JParserPlugin.kt). The published plugin uses only `src/main`. [Checkout bootstrap](../buildSrc/build.gradle.kts)

### The TestLib library

```text
examples/TestLib/lib/
  base/                            handwritten binding input, optional for TestLib
  builder/build.gradle.kts         Kotlin DSL binding and native build settings
  builder/src/main/java/demo/testlib/build/BuildLib.java   direct SDK entry point
  builder/src/main/cpp/
    TestLib.idl                    portable declarations
    source/TestLib/
      include/testlib/TestLib.hpp
      src/MethodTest.cpp
    source/extensions/validation/Positive.cpp
  core/src/main/java/demo/testlib/  compile-only public declarations
  bindings/
    jni/src/main/java/             JNI implementation
    ffm/src/main/java/             FFM implementation
    web/src/main/java/           TeaVM Java adapter
    cpp/src/main/java/             jNative imports
    web/build/emscripten/web_wasm/lib/       testlib.js and testlib.wasm
```

These module roles apply to TestLib, ManualLib and each library in SharedLib. For example, `libA/bindings/ffm` and `libB/bindings/ffm` produce `corelib-ffm` and `writer-ffm` respectively.

| Library module | What the library author or game gets from it |
|---|---|
| `base` | Handwritten Java declarations, language-based native bodies and Java adapter overrides. They can define the whole binding or override selected methods. TestLib uses WebIDL. ManualLib supplies all its declarations here. |
| `builder` | The library author configures the native source or prebuilt inputs, Java package and prerequisites here. Its tasks generate sources, configure Java compilation, build native libraries and publish the API, adapters, recipe, headers and native SDKs. |
| `core` | Publishes compile-only declarations for the `TestLib` facade and types such as `MethodTest`. The marker in this JAR and in each platform JAR lets the Java Builder discover the binding recipe. |
| `bindings/jni`, `bindings/ffm` | Generated JNI and FFM implementations and their host classifiers. [ManualLib example](#manuallib-jni-modules) |
| `bindings/web` | Java browser adapter and Emscripten `wasm-standalone` or `wasm-shared` classifier. |
| `bindings/cpp` | jNative imports, C++ header and the configured native library classifiers. |

### Customizing the default layout

Use the example layout as a starting point for a new project. Register the modules you use in `settings.gradle.kts`. With the default module names, the library’s `jParser` block needs no layout settings. Desktop launchers depend on the game core. Browser launchers depend on their native runtime artifacts. Only the builder applies the jParser plugin.

```kotlin
include(":lib:base", ":lib:builder", ":lib:core")
include(":lib:bindings:jni", ":lib:bindings:ffm", ":lib:bindings:web", ":lib:bindings:cpp")
include(":app:core", ":app:platform:desktop:jni", ":app:platform:desktop:ffm", ":app:platform:desktop:cpp")
include(":app:platform:web:js", ":app:platform:web:wasm", ":app:platform:web:cpp")
include(":app:platform:android:jni", ":app:platform:android:cpp", ":app:platform:ios:cpp")
```

To keep the default Gradle paths and move files on disk, set `projectDir` in your settings after including the projects. For example, `project(":app:platform:desktop:jni").projectDir = file("launchers/jvm")` moves the JNI launcher to `launchers/jvm` while keeping its existing task path. When moving an entire tree, map each registered project in that tree. Likewise, `project(":lib:base").projectDir = file("inputs")` makes the library plugin read handwritten bindings from `inputs/src/main/java`.

To use different Gradle project names, register those paths in settings. For a builder at `:lib:builder`, this configuration selects binding modules under `:lib:adapters` and the web binding in `:lib:browser`.

```kotlin
jParser {
    bindingsModulePath.set("adapters")
    moduleWebSuffix.set("browser")
}
```

The standalone Java SDK can also relocate the binding modules or select individual Java source directories.

```java
builder.bindingsDirectory(new File("../adapters"))
       .adapterSource(LibraryBackend.WEB, new File("../browser/src/main/java"));
```

A per-backend override takes precedence over its parent setting. Gradle provides `moduleJNISuffix`, `moduleFFMSuffix`, `moduleCppSuffix`, `moduleWebSuffix` and `moduleCoreSuffix`. In Java, use `baseSource(File)` and `coreSource(File)` to change the handwritten input and compile-only API directories. The Gradle plugin also accepts `baseSourceDir` for an explicit input directory.

Each binding uses only `java-library`. The [JNI binding](../examples/TestLib/lib/bindings/jni/build.gradle.kts) defines standard `Jar` tasks, selects the native file with `from` and sets `archiveClassifier` for each desktop or Android target. The builder connects the selected tasks to their native producers and outgoing configurations. Its local `runtimeElements` also carries one host native JAR. The debug and release desktop tasks both replace that file. The Java-only runtime and native variants are published separately. The plugin follows `bindings/<backend>` for Java sources and native packages. Set `emscriptenDirectory` in Gradle or `emscriptenDirectory(File)` in Java to set the native Wasm output directory. [TestLib builder](../examples/TestLib/lib/builder/build.gradle.kts)

The [TestLib desktop JNI launcher](../examples/TestLib/app/platform/desktop/jni/build.gradle.kts) declares `implementation(project(":examples:TestLib:lib:bindings:jni"))`. Run `:examples:TestLib:lib:builder:jni_windows_x64_release` to create the native JAR. The Java `run` task uses the last installed host JAR, so repeat the builder task after a native change. FFM uses `ffm_windows_x64_release` the same way. Library publication and verification tasks still build their inputs. Combined launches select the Java binding and the game binary. Each library in a multi-library source build should have a distinct Gradle group.

A library can also apply the plugin in one Gradle project. In that layout each backend build generates its inputs automatically. `:jar` packages the portable API and `:jni_jar`, `:ffm_jar`, `:web_jar` and `:cpp_jar` package the adapters. Separate target projects are an authoring choice. A library with several public modules can set `apiArtifact` to its existing Maven artifact name. The Gradle builder uses `project.group` as its default Maven group and falls back to the Java package when the group is empty.

### The example game

Each example owns its checks in `app/core`. `TestLibApp`, `ManualLibApp` and `SharedLibApp` load their libraries before testing the portable Java API. Desktop and mobile native launchers report their result on the console, Android JNI reports to logcat and browser launchers report to the JavaScript console. The verification tasks reject errors and missing success markers.

```text
examples/TestLib/app/
  core/src/main/
    java/demo/game/
      Game.java        binding checks, also called by jNative
      TestLibApp.java  loads the library and reports the console result
    resources/{index.html,main.js}     shared TeaVM browser entry point
  platform/
    desktop/
      ffm/         build.gradle.kts and FfmMain.java
      jni/         build.gradle.kts and JniMain.java
      cpp/         CppMain.java and BuildTestLibApp.java
    android/
      jni/         Android application and MainActivity.java
      cpp/         Android jNative build and adb launcher
    ios/
      cpp/         iOS jNative build for the simulator or device
    web/
      js/          TeaVM JavaScript application
      wasm/        TeaVM Wasm GC application
      cpp/         jNative with Emscripten
```

| Game module | What it does in TestLib |
|---|---|
| `app/core` | Holds `Game.verify(TestLib)` and `TestLibApp`. The application runs those checks when the library is ready and prints the result. |
| `app/platform/desktop/jni` | Starts `TestLibApp` with the JNI binding and native runtime JAR on the classpath. |
| `app/platform/desktop/ffm` | Starts the same application with the FFM module’s `TestLib`. |
| `app/platform/desktop/cpp` | Builds and runs `CppMain` with jNative and the static or shared TestLib SDK. |
| `app/platform/android/jni` | Builds a debug APK with the selected JNI runtime and runs the activity on the selected device. |
| `app/platform/android/cpp` | Links the Android static SDK into a command-line app for the selected ABI. |
| `app/platform/ios/cpp` | Runs an iPhone simulator executable or links the device executable. |
| `app/platform/web/js` | Compiles the Java checks with TeaVM to JavaScript and loads the Emscripten Wasm library. |
| `app/platform/web/wasm` | Loads the TeaVM Wasm GC app and the native Emscripten Wasm binary through their JavaScript runtimes. |
| `app/platform/web/cpp` | Uses jNative and Emscripten to link the C++ SDK into the browser app. |

The checkout resolves the game core’s Maven dependency to the local library project. A standalone game can resolve the same coordinate from Maven. [Game dependencies](../examples/TestLib/app/core/build.gradle.kts) · [JNI launcher](../examples/TestLib/app/platform/desktop/jni/src/main/java/demo/game/JniMain.java) · [FFM launcher](../examples/TestLib/app/platform/desktop/ffm/src/main/java/demo/game/FfmMain.java)

Each C++ launcher owns a Java build program under `app/platform/<target>/cpp/src/main/java`. TestLib has separate [desktop](../examples/TestLib/app/platform/desktop/cpp/src/main/java/demo/game/BuildTestLibApp.java), [Android](../examples/TestLib/app/platform/android/cpp/src/main/java/demo/android/BuildTestLibApp.java), [iOS](../examples/TestLib/app/platform/ios/cpp/src/main/java/demo/ios/BuildTestLibApp.java) and [Emscripten](../examples/TestLib/app/platform/web/cpp/src/main/java/demo/web/BuildTestLibApp.java) builds. Each calls `NativeBuilder.create()` with its own target settings. The [desktop launcher](../examples/TestLib/app/platform/desktop/cpp/build.gradle.kts) defines `runJNativeStatic` and `runJNativeShared`.

The C++ module runs its build program as a Java source file on the host and excludes it from `compileJava`. The app core has no dependency on jNative. A standalone app needs only its own core and selected platform modules, the version catalog and the published dependencies.

### Example libraries

| Native library project under `examples/` | What its game exercises |
|---|---|
| `TestLib/lib` | Exercises scalar input and return values, mixed arguments, overloaded methods and constructors, strings, buffers, object arguments, borrowed returns, native array accessors, callbacks and exceptions. |
| `ManualLib/lib` | Java methods define the binding without WebIDL. A C body calls the native sum. A C++ body checks arithmetic overflow and throws. A JS body customizes one browser call. |
| `SharedLib/libA` | `corelib` owns the native `State` and hosts the web extensions. |
| `SharedLib/libB` | `writer` depends on A and writes to its state. |
| `SharedLib/libC` | `reader` also depends on A. Reading B’s value through C checks that both extensions share one native core. |
| `SharedLib/libD` | `label` has independent state. The default desktop launcher keeps it shared even when other libraries link statically. |

The [TestLib IDL](../examples/TestLib/lib/builder/src/main/cpp/TestLib.idl) uses the Emscripten Binder dialect. [Game.verify](../examples/TestLib/app/core/src/main/java/demo/game/Game.java) exercises the generated APIs. Run `:verifyDesktopExamples`, `:verifyBrowserExamples`, `:verifyAndroidExamples` and `:verifyIosExamples` on their respective hosts. The direct [Node assertions](../checks/src/main/webidl/check.cjs) test the upstream Binder separately from the Java adapters.

| TestLib feature | Observable checks |
| --- | --- |
| [Scalars](../examples/TestLib/app/core/src/main/java/demo/game/scenarios/ScalarCalls.java) and [overloads](../examples/TestLib/app/core/src/main/java/demo/game/scenarios/ObjectCalls.java) | Signed and unsigned bit patterns through 64 bits, floating-point values, mixed arguments, named constructors and omitted defaults. Distinct IDL names plus `[BindTo]` handle same-arity overloads. |
| [Strings and transfers](../examples/TestLib/app/core/src/main/java/demo/game/scenarios/TransferCalls.java) | UTF-8, C-string termination, embedded zero bytes in length-aware strings, read-only and undersized buffer checks. |
| [Arrays](../examples/TestLib/app/core/src/main/java/demo/game/scenarios/ArrayCalls.java) and [raw buffers](../examples/TestLib/app/core/src/main/java/demo/game/scenarios/RawArrayCalls.java) | Typed object containers, null pointer elements, multiple array arguments, contiguous booleans, counts and writable byte, short, int and float data. Heap and direct buffer slices preserve position and limit. |
| [Fields](../examples/TestLib/app/core/src/main/java/demo/game/scenarios/FieldCalls.java) and [members](../examples/TestLib/app/core/src/main/java/demo/game/scenarios/MemberCalls.java) | Static, instance and read-only attributes, nullable pointers, `any` and `VoidPtr`, const references, value copies, indexed reads and writes, and `[BoundsChecked]` failures. |
| [Inheritance](../examples/TestLib/app/core/src/main/java/demo/game/scenarios/InheritanceCalls.java) | A derived instance and its borrowed base view share an address and virtual dispatch. Finish using the base reference before disposing the derived instance. Repeated `dispose()` and `close()` destroy the derived and base objects exactly once. |
| [Enums](../examples/TestLib/app/core/src/main/java/demo/game/scenarios/EnumCalls.java) | Global, nested, scoped and namespace-qualified constants, signed sparse values, Java renaming, ignored declarations, callbacks and recovery after invalid values. |
| [Operators](../examples/TestLib/app/core/src/main/java/demo/game/scenarios/OperatorCalls.java) | All 31 operator spellings exercised with Emscripten 7.0.3, including indexing, compound assignment, shifts, logic, inherited operations, qualified types and three-way comparison in C++20. |
| [Named callbacks](../examples/TestLib/app/core/src/main/java/demo/game/scenarios/NamedCallbacks.java) | Twelve virtual methods on a single implementation, five manual methods, native defaults and a partial override, retained registrations, borrowed provider results, exception delivery and recovery. |
| [Typed callbacks](../examples/TestLib/app/core/src/main/java/demo/game/scenarios/TypedCallbacks.java) and [listeners](../examples/TestLib/app/core/src/main/java/demo/game/scenarios/CallbackCalls.java) | Scalar, enum, pointer, string, buffer and array results, nested dispatch, replacement, unregistration, worker delivery where available and expiry of borrowed arguments. |

Use `Derived implements Base;` for ordinary inheritance. Use `[Prefix]` to qualify a C++ type, `[NoDelete]` for borrowed or static-only interfaces, and `[JSImplementation]` for native virtual callbacks. The generator keeps jParser-specific metadata in comments, including `//[-RENAME=select]` and `/* @jparser Scoped */`. The parser reports ambiguous overloads and unsupported callback ownership before native compilation.

**Emscripten WebIDL compatibility.** The upstream Binder takes one input IDL and one output basename. The Builder reads the library’s IDL to generate Java and the native ABI. It appends the SDK transfer interfaces the library uses to a build copy at `build/generated/jparser/webidl/library.idl`. Web and web-static builds pass this single file to `webidl_binder.py` and compile the resulting C++ glue against the SDK and library headers. TeaVM uses the jParser adapter. Run `:verifyWebIdl` to execute the upstream JavaScript glue with TestLib’s native library in Node. [Binder integration check](../checks/src/main/webidl/check.cjs) · [Emscripten WebIDL Binder](https://emscripten.org/docs/porting/connecting_cpp_and_javascript/WebIDL-Binder.html)

#### SDK transfer types

Use `DOMString` directly for native C strings. For example, TestLib declares `[Const] DOMString describe([Const] DOMString text, long index);` and jParser generates `String describe(String text, int index)`. The C++ method accepts and returns `const char*`. The input buffer is valid during the native call, and the bridge copies the returned UTF-8 text into the Java result. At this C boundary the first zero byte terminates the string. [Native method](../examples/TestLib/lib/builder/src/main/cpp/source/TestLib/include/testlib/MethodTest.hpp)

For a C++ method such as `std::string surround(const std::string& prefix, const std::string& text)`, write `[Value] static NativeText surround([Ref] NativeText prefix, [Ref] NativeText text);` in your library’s interface. Java sees `String surround(String prefix, String text)`, including text with embedded zero bytes. C++ code can use the matching standard library types directly or include `<jparser/NativeTypes.hpp>` and refer to names such as `jparser::NativeText` and `jparser::NativeWide`. The SDK installs the header and includes it in the library’s headers archive. [SDK header](../jParser/gen/gen-core/src/main/resources/com/github/xpenatan/jparser/generator/NativeTypes.hpp) · [Transfer scenarios](../examples/TestLib/app/core/src/main/java/demo/game/scenarios/TransferCalls.java)

The Java Builder and Gradle plugin supply the following interfaces. [SDK WebIDL](../jParser/gen/gen-idl/src/main/resources/com/github/xpenatan/jparser/model/NativeTypes.idl)

| WebIDL interface | Java representation |
|---|---|
| `NativeText`, `NativeBytes`, `NativeWide` | `String`, `ByteBuffer`, `long` (unsigned 64-bit bit pattern), respectively |
| `NativeBools`, `NativeOctets`, `NativeShorts`, `NativeInts`, `NativeLongs`, `NativeFloats`, `NativeDoubles` | `boolean[]`, `byte[]`, `short[]`, `int[]`, `long[]`, `float[]`, `double[]`, respectively |
| `NativeObjects_SampleValue` | `SampleValue[]`, backed by `jparser::NativeObjects<SampleValue>` or `std::vector<SampleValue*>`. The SDK emits the IDL declaration and C++ alias for each referenced element type. |

Use a typed name such as `NativeObjects_SampleValue` when passing a native container. The element comes from the IDL. A locally declared container can also supply the element through its typed `at(index)` method. The reader rejects ambiguous untyped containers. Raw `SampleValue[]` in the IDL describes a native pointer array with a count. Primitive raw array overloads accept aligned little-endian `ByteBuffer` slices and validate the remaining range before entering C++. [TestLib declarations](../examples/TestLib/lib/builder/src/main/cpp/TestLib.idl)

For a functional callback, declare the native base and an Emscripten `JSImplementation` with one `invoke` method. The array callback in TestLib uses these declarations:

```webidl
interface ArrayCallback {
};

[JSImplementation="ArrayCallback"]
interface ArrayCallbackImpl {
    void ArrayCallbackImpl();
    NativeInts invoke(NativeInts values);
};
```

`NativeInts` exposes a C++ vector through its constructor, size, append and indexed read methods. jParser exposes it as `int[]` by default. A Java callback implements `int[] invoke(int[] values)`. A Binder JavaScript callback receives a borrowed native address, wraps it as `NativeInts`, and returns the address of a live result vector. TestLib copies that vector before the native call returns. Keep the result alive through the call and unregister a retained JS listener before destroying it. Java-only mapping hints belong in comments so Emscripten sees ordinary Binder declarations. Use distinct Binder names with `[BindTo]` when overloads have the same arity. A trailing `//[-RENAME=select]` comment can keep those methods overloaded in Java. For a same-arity constructor such as `MethodTest.fromText`, expose a static C++ factory returning a freshly allocated object and end its declaration with `//[-NEW_OBJECT]`. Java keeps the corresponding `createMethodTest(String)` overload and the returned object owns its handle. [TestLib declarations](../examples/TestLib/lib/builder/src/main/cpp/TestLib.idl) · [Native callback interfaces](../examples/TestLib/lib/builder/src/main/cpp/source/TestLib/include/testlib/CallbackInterfaces.hpp)

A one-argument instance setter retains its callback until replacement, removal or close. Mark a parameter `/* @jparser Scoped */` when the native method uses it during that call. The generated adapter releases its registration on both success and failure. For example, `CallbackTest.evaluate` accepts two scoped callbacks and returns their computed result. During an upcall, the generated bridge keeps its typed C++ arguments in a frame for that invocation. Java reads the arguments and writes the result through generated ABI operations. A nested call gets a separate frame. Borrowed objects passed to Java expire when the callback returns. For an object-pointer array input, the native function receives a vector of borrowed pointers. For indexed access to objects owned by native storage, TestLib returns a borrowed element from `SampleValues.at`. jParser does not define ownership for callbacks that transfer a native object to the caller or accept another callback as an argument.

**SharedLib** exercises the core-and-extensions arrangement used by libraries such as ImGui. Only A owns the current context. The game creates two states, writes through B and observes the change through C, switches the active state, and verifies that disposing an extension or the inactive state preserves the active one. C reports an error when no context exists. D has independent state. Run `:verifyExamples` for the cross-backend games and `:gradle-plugin:verifyExtensionBinaries` for the native archive and linkage checks. [Shared game](../examples/SharedLib/app/core/src/main/java/demo/game/Game.java) · [Context scenarios](../examples/SharedLib/app/core/src/main/java/demo/game/scenarios/ExtensionContexts.java) · [C++ launcher](../examples/SharedLib/app/platform/desktop/cpp/build.gradle.kts)

## TestLib from C++ to Java

This excerpt follows one constructor, `add` and `value` from the larger TestLib binding. The native `add` returns a status so it can report overflow. Its portable Java signature is `void add(int delta)`. The `/* @jparser Status */` hint tells the builder to check the signed 32-bit return value. Zero means success. [C++ declaration](../examples/TestLib/lib/builder/src/main/cpp/source/TestLib/include/testlib/TestLib.hpp) · [Native implementation](../examples/TestLib/lib/builder/src/main/cpp/source/TestLib/src/MethodTest.cpp)

```webidl
interface MethodTest {
    void MethodTest(long initial);
    /* @jparser Status */ void add(long delta);
    long value();
};
```

TestLib’s builder module configures the plugin with its Maven group and binding inputs.

```kotlin
import com.github.xpenatan.jparser.builder.tool.LibraryBackend

plugins {
    id("com.github.xpenatan.jParser")
}

val webGenerator = if (System.getProperty("os.name").startsWith("Windows")) "MinGW Makefiles" else "Unix Makefiles"

jParser {
    shared {
        mavenGroup.set("example.testlib")
        libName.set("testlib")
        packageName.set("demo.testlib")
        facadeName.set("TestLib")
        idlFile.set(file("src/main/cpp/TestLib.idl"))
        nativeHeader.set("testlib/TestLib.hpp")
        prebuiltSdk(providers.gradleProperty("testlibEngine"), "testlib_engine")

        // The Builder defaults to C++17. TestLib needs C++20 for <=>.
        cmake("-DCMAKE_CXX_STANDARD=20", "-DCMAKE_CXX_STANDARD_REQUIRED=ON", "-DCMAKE_POSITION_INDEPENDENT_CODE=ON")
        cppSourcePath("src/main/cpp/source/TestLib")
        addCppSource("src/main/cpp/source/extensions")
        cppInclude("src/**", "validation/**/*.cpp", "validation/**/*.cc")
        cppExclude("**/benchmarks/**")
        cppFlags("-DTESTLIB_ENABLE_VALIDATION=1")

        // Find the optional prebuilt engine beside the binding.
        linux { cmake("-DCMAKE_INSTALL_RPATH=\$ORIGIN") }
        macos { cmake("-DCMAKE_INSTALL_RPATH=@loader_path") }
        android {
            architectures("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
            androidNdkToolchain()
            cmake("-G", "Ninja")
            cmake("-DANDROID_ABI=@ARCH@", "-DANDROID_PLATFORM=android-26")
        }
        web {
            emscriptenToolchain()
            webIdlBinder("python") // Optional compatibility check.
            cmake("-G", webGenerator)
        }
    }

    jni("debug") {
        generateTask(true)
        cmake("-DCMAKE_BUILD_TYPE=Debug", "-DBUILD_SHARED_LIBS=ON")
        windows {}
        linux {}
        macos {}
        android {}
    }

    jni("release") {
        primaryArtifact()
        cmake("-DCMAKE_BUILD_TYPE=Release", "-DBUILD_SHARED_LIBS=ON")
        windows {}
        linux {}
        macos {}
        android {}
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
        windows { includeBridge(LibraryBackend.JNI, LibraryBackend.FFM) }
        linux { includeBridge(LibraryBackend.JNI, LibraryBackend.FFM) }
        macos { includeBridge(LibraryBackend.JNI, LibraryBackend.FFM) }
        android {}
        ios {
            cmake("-DCMAKE_SYSTEM_NAME=iOS")
            architecture("arm64", "-DCMAKE_OSX_ARCHITECTURES=arm64", "-DCMAKE_OSX_SYSROOT=iphoneos")
            architecture("simulator-arm64", "-DCMAKE_OSX_ARCHITECTURES=arm64", "-DCMAKE_OSX_SYSROOT=iphonesimulator")
            architecture("simulator-x86_64", "-DCMAKE_OSX_ARCHITECTURES=x86_64", "-DCMAKE_OSX_SYSROOT=iphonesimulator")
            cmake("-G", "Unix Makefiles")
            cmake("-DCMAKE_OSX_DEPLOYMENT_TARGET=15.0", "-DCMAKE_XCODE_ATTRIBUTE_CODE_SIGNING_ALLOWED=NO")
        }
        web {
            cFlags("-pthread")
            cppFlags("-pthread", "-fwasm-exceptions", "-sWASM_LEGACY_EXCEPTIONS=0")
            linkerFlags("-pthread", "-fwasm-exceptions", "-sWASM_LEGACY_EXCEPTIONS=0")
            cppFlags("-Wall")
        }
    }

    web("release") {
        primaryArtifact()
        generateTask(true)
        cmake("-DCMAKE_BUILD_TYPE=Release")
        cppFlags("-fexceptions")
        linkerFlags("-fexceptions", "--no-entry")
        linkerFlags("-sEXPORTED_FUNCTIONS=@JP_WEB_EXPORTS@")
        linkerFlags("-sMODULARIZE=1", "-sEXPORT_NAME=jp_testlib")
        linkerFlags("-sALLOW_MEMORY_GROWTH=1", "-sALLOW_TABLE_GROWTH=1")
        linkerFlags("-sEXPORTED_RUNTIME_METHODS=HEAP8,UTF8ToString,addFunction,removeFunction")
        cppFlags("-Wall")
        linkerFlags("-sASSERTIONS=1")
    }
}
```

The Builder writes compile-only declarations such as `MethodTest.java` and `TestLib.java` to `lib/core/src/main/java/demo/testlib/`. The game core uses `compileOnlyApi` so downstream modules can compile against those signatures and resolve recipes. Gradle resolves the core module from the project layout. The standalone Builder defaults to `../core/src/main/java` relative to the builder directory and accepts an explicit `coreSource(File)`.

Each JNI, FFM and TeaVM web module supplies concrete classes under the same public names. Their methods call static bindings in `demo.testlib.natives.TestLibNatives`. The C++ binding module generates jNative imports under the same names. Enable `obfuscateBindings(true)` on the Java Builder or in the Gradle extension for deterministic opaque holder and operation names. The public Java API and explicitly bound external symbols keep their names. The standalone SDK defaults to `bindings/<backend>/src/main/java` and accepts `adapterSource(LibraryBackend, File)` for a custom source root. The TeaVM apps load the corresponding Emscripten library. The generator marks the Java files it owns, removes obsolete generated classes and preserves handwritten classes in the same package. Running `clean` on a module removes Java files marked as generated for that library. Cleaning the builder covers its core and all four binding source roots. The next build regenerates them.

The C facade, JNI and FFM C++ glue, web loader, recipe and discovery marker are build products under `lib/builder/build/generated/jparser/`. jParser also writes its CMake project under the build directory.

**Selecting native sources.** Set the primary directory with Java’s `cppSource(File)` or Gradle’s `cppSourcePath(...)`. Its `include/` directory supplies the public headers. Call `addCppSource(...)` once for each additional source directory. The Builder recursively discovers `.c`, `.C`, `.cc`, `.cpp`, `.cxx` and `.c++` files. With no include filters it selects all discovered files. A header-only library can supply just `include/`.

Each glob is case-sensitive and matches a path relative to **each source root**. Use `/` between directories. A literal path selects one file, `*` matches within one segment, `?` matches one character within a segment, and `**/` matches zero or more directories. Repeated `cppInclude(...)` calls accumulate alternatives. A `cppExclude(...)` match always removes the file, including when source roots overlap. The Builder compiles each selected file once per target and detects new and removed sources on subsequent builds.

In TestLib the first root contributes `src/MethodTest.cpp` and the second contributes `validation/Positive.cpp`, which implements `MethodTest.requirePositive()`. A new `validation/nested/check.cc` is picked up automatically. A file under `validation/benchmarks/` is skipped, even if its extension matches. [TestLib Java Builder](../examples/TestLib/lib/builder/src/main/java/demo/testlib/build/BuildLib.java) · [SDK build template](../jParser/gen/gen-build/src/main/resources/com/github/xpenatan/jparser/native-project.cmake)

When only the primary directory is configured and it contains a `CMakeLists.txt`, jParser delegates to that project. Its target defaults to `<library>_impl`, such as `testlib_impl`. Set `cmakeTarget` to use a different target name. Source selection rules and additional source roots require a source directory without its own CMake project. A configured prebuilt variant uses its supplied binary and headers and skips source discovery.

### Native build settings

The [TestLib Gradle builder](../examples/TestLib/lib/builder/build.gradle.kts) delegates to the SDK. The SDK resolves defaults first, then library-wide settings, shared platform settings, named binding settings, binding platform settings and finally architecture-specific settings. The top-level `web` block selects the Java browser adapter directly and inherits library defaults. `cpp.web` selects a C++ SDK for a browser app. Set `BUILD_SHARED_LIBS` for JNI, FFM and C++ in the named block or its platform. `OFF` packages a static library and `ON` packages a shared library. The name only labels the task. Check that your toolchain can produce the chosen format and the application can load or link it.

The Java Builder defaults to ABI major 1, C++17 and a CMake 3.20 header declaring C and CXX. Use `abiMajor(2)` in Java or `abiMajor.set(2)` in Gradle to change the native symbol version. Replace both CMake header lines with `cmakeLists("cmake_minimum_required(VERSION 3.25)", "project(engine LANGUAGES CXX)")`. An empty `cmakeLists()` emits neither declaration.

Selecting Windows or Linux gives x86_64. Selecting macOS gives x86_64 and aarch64. Use `architectures("aarch64")` to replace the inherited macOS list. Android and iOS require explicit architectures. Use `@ARCH@` in cache definitions or `architecture(name, ...)` to map a name to compiler settings. TestLib distinguishes iPhone and simulator SDKs this way.

```java
library.shared(s -> {
    s.cmake("-DCMAKE_CXX_STANDARD=20", "-DTRACE=ON");
    s.windows(w -> w.cmake("-U", "TRACE"));
});
library.jni("release", jni -> {
    jni.cmake("-DBUILD_SHARED_LIBS=ON");
    jni.windows();
    jni.linux(l -> l.cmake("-DTRACE=OFF"));
});
```

Windows receives C++20 without `TRACE`. Linux receives C++20 and `TRACE=OFF`. Use `clearCmake()` to remove inherited cache entries and the generator, then provide any required linkage again. The header and compiler flags are independent. The Builder passes `-U` to CMake for removed cache keys. Use a fresh CMake build directory when switching generators.

The Builder leaves `CMAKE_TOOLCHAIN_FILE` unset by default. Java and Gradle share these opt-in [SDK helpers](../jParser/gen/gen-build-tool/src/main/java/com/github/xpenatan/jparser/builder/NativeBuildOptions.java).

| Call | CMake setting |
| --- | --- |
| `androidNdkToolchain()` | `CMAKE_TOOLCHAIN_FILE=$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake` |
| `emscriptenToolchain()` | `CMAKE_TOOLCHAIN_FILE=$EMSDK/upstream/emscripten/cmake/Modules/Platform/Emscripten.cmake` |
| `webIdlBinder("python")` | `JP_WEBIDL_BINDER=$EMSDK/upstream/emscripten/tools/webidl_binder.py` and `JP_WEBIDL_PYTHON=python` |

When the corresponding environment variable is missing, these calls leave the settings unchanged so desktop builds still work. For a cross-build, set the SDK variable or supply your own toolchain with `cmake("-DCMAKE_TOOLCHAIN_FILE=/path/to/custom.cmake")`. The Android examples pass the selected ABI through `ANDROID_ABI=@ARCH@` and target API 26. The NDK derives `CMAKE_ANDROID_ARCH_ABI` and defaults to `c++_static`.

CMake leaves the install RPATH empty by default. The SharedLib reader and writer use `$ORIGIN` on Linux and `@loader_path` on macOS to locate `corelib` beside the installed binding. TestLib uses them for its optional prebuilt engine. Omit both settings for a self-contained library.

A C++ static SDK includes extra adapters only when requested through `includeBridge` and the corresponding binding is configured. The desktop examples request JNI bridge source and compiled FFM glue for combined loading. CMake cache entries accept external `-D` overrides when configuring an exported project. Keep linkage consistent with its classifier.


| Scope | Enabled by TestLib |
| --- | --- |
| `jni` | Debug and Release shared libraries for Windows, Linux, macOS and Android |
| `ffm` | Windows, Linux, and macOS shared libraries |
| `cpp` | Both linkages on desktop, static on Android, iOS and web |
| `web` | One Java adapter and the native Wasm library with any required JavaScript glue |

Use `cmake` for CMake arguments and `cFlags`, `cppFlags` or `linkerFlags` for toolchain arguments. For example, `cmake("-DCMAKE_CXX_STANDARD=20")` sets a CMake cache entry and `cppFlags("-DTESTLIB_ENABLE_VALIDATION=1")` passes a macro directly to the C++ compiler. A more specific cache entry overrides an earlier one. Compiler and linker flags accumulate in order. Static SDKs can carry linker flags for the final application. TestLib requires C++20 for its three-way comparison. The SharedLib reader and writer inherit C++17 because the generated dependency check uses `std::string_view`. The examples select Release for Windows C++ libraries to match the C runtime of the jNative launchers. All examples specify build types explicitly.

Use `plan.tasks()` to list all declared platforms and named configurations on any host. The Gradle plugin registers those tasks before checking host requirements. Desktop builds require the target OS and architecture. iOS builds require macOS and Xcode. The SDK keeps other desktop platforms out of `plan.requests()` and local publications. Their generation tasks write separate platform-qualified CMake projects, such as `build/cmake/macos-aarch64-static` on Windows. Use `plan.describe()` for the task and output inventory. The `shared {}` block supplies defaults and creates no tasks of its own. Configure platform and variant options inside the corresponding binding blocks. The SDK rejects ambiguous selections and missing packaging settings.

**Named builds.** Every binding requires a nonblank name. Use `primaryArtifact()` to publish a configuration with the base platform classifier. Omit it to keep the configuration name on the classifier. Each `jni`, `ffm`, `cpp` or `web` block inherits library-wide settings and declares its own targets. Names become snake_case in tasks, directories and classifiers. For example, `jni("fastMath")` adds `jni_windows_x64_fast_math` on Windows x64 and `jni_android_fast_math` if it declares Android. Names must be unique within a backend after normalization. You can reuse a name across backends.

CMake and the compiler choose the build type, generator and compiler flags when omitted. The examples request PIC, platform-specific runtime paths, mobile build settings and Emscripten runtime features explicitly. Use `cmake("-G", "Ninja")` to select a generator. Set the Java release on the owning Java compilation or pass it to the SDK compiler method. Pass each `-DNAME=value` as a single argument. Pass `-G` and the generator name as separate arguments. A block can override library-wide definitions from `shared`, and a platform can override its block. A name such as `debug` has no effect on CMake. Set `CMAKE_BUILD_TYPE` explicitly to change the configuration used for configure, build, install and the exported presets.

```kotlin
jni("fastMath") {
    cmake("-DCMAKE_BUILD_TYPE=Release", "-DBUILD_SHARED_LIBS=ON")
    windows { architectures("x86_64") }
    android {
        architectures("arm64-v8a")
        androidNdkToolchain()
        cmake("-DANDROID_ABI=@ARCH@", "-DCMAKE_BUILD_TYPE=RelWithDebInfo")
    }
}
```

The Java Builder accepts the same name. Select it when requesting a target from the plan.

```java
library.jni("fastMath", jni -> {
    jni.cmake("-DCMAKE_BUILD_TYPE=Release", "-DBUILD_SHARED_LIBS=ON");
    jni.windows(o -> o.architectures("x86_64"));
    jni.android(options -> {
        options.architectures("arm64-v8a");
        options.androidNdkToolchain();
        options.cmake("-DANDROID_ABI=@ARCH@", "-DCMAKE_BUILD_TYPE=RelWithDebInfo");
    });
});
var plan = library.plan();
var target = plan.require(LibraryBackend.JNI, "fastMath", "windows", NativeVariant.SHARED);
var install = plan.buildNative(target, plan.generateBindings(), List.of());
```

On Windows x64, this produces a separate install under `jParser/jni_fast_math/shared` in the builder output directory. The native classifier is `windows-x86_64-fast_math`. All JNI blocks use the same generated Java binding.

### Native debug symbols

The selected CMake configuration and toolchain determine debug information for JNI, FFM, C++ and web. jParser passes through explicit options and leaves symbol generation, stripping and packaging to your build. Put compiler-specific settings in the relevant platform block or in your CMake project if the same platform uses multiple compilers.

For a Linux build using Clang, this example requests line tables for C and C++ sources. The Windows build uses its own toolchain settings.

```kotlin
jni("trace") {
    cmake("-DBUILD_SHARED_LIBS=ON")
    linux {
        architectures("x86_64")
        cFlags("-gline-tables-only")
        cppFlags("-gline-tables-only")
    }
    windows { architectures("x86_64") }
}
```

The same configuration in Java uses the platform’s options directly.

```java
library.jni("trace", jni -> {
    jni.cmake("-DBUILD_SHARED_LIBS=ON");
    jni.linux(options -> {
        options.architectures("x86_64");
        options.cFlags("-gline-tables-only");
        options.cppFlags("-gline-tables-only");
    });
    jni.windows(o -> o.architectures("x86_64"));
});
```

Use `linkerFlags` for explicit link options and `cmake` for cache definitions. The final application controls the link step for a static library.

### Exporting CMake projects

**Generate CMake without compiling.** Call `library.generateCMake(NativeVariant.STATIC)` from Java or run the named Gradle task below. Gradle writes `examples/TestLib/lib/builder/build/cmake/static/CMakeLists.txt` and `CMakePresets.json`. Java writes `cmake/<variant>/` under the Builder's configured output directory. The project references native sources and generated bindings in the current checkout. Regenerate it after moving the checkout or changing the Builder settings.

```powershell
.\gradlew.bat :examples:TestLib:lib:builder:cpp_windows_x64_release_static_generate
```

Use `generateTask(true)` on a `jni`, `ffm`, `cpp` or `web` block to expose its companion tasks. For example, TestLib’s `web_wasm_release_generate` and `cpp_web_release_static_generate` export separate Emscripten projects. The option defaults to false and affects only that block. Find each companion beside its build task in groups such as `jparser_cpp_windows` and `jparser_web`. Use `-PandroidAbi=arm64-v8a` or `-PiosTarget=ios-simulator-arm64` for a single mobile target.

Java callers can export any selection directly, even with the option disabled.

```java
var plan = library.plan();
var desktop = plan.tasks().stream()
        .filter(task -> task.name().equals(LibraryTask.desktopName("cpp", "release_static")))
        .findFirst().orElseThrow();
var projects = plan.generateProjects(desktop.requests());
```

Generation writes source files and CMake presets without running CMake, compiling the library or packaging dependencies. For a library with prerequisites, the export directory ends in `-export` to keep resolved imports intact. Supply `JP_DEPENDENCY_INCLUDES` and, for native linkages, `JP_LIBRARIES` as CMake cache lists when building that export manually. Java callers with existing archives can use `generateCMake(variant, archives)` to include SDKs or web prerequisite headers. A normal Gradle build resolves the prerequisites automatically.

To compile the exported library later, open the returned directory in a CMake IDE or run the two commands below from that directory with CMake 3.21 or later. Use an activated Emscripten shell for the web preset.

```shell
cmake --preset library
cmake --build --preset library
```

To have jParser build and package the native SDK, use `library.buildNative(NativeVariant.STATIC)` or `:examples:TestLib:lib:builder:cpp_windows_x64_release_static`. Both use the generated CMake configuration and assemble the SDK under `jParser/<variant>/` in the Builder output directory.

The game code is the same across all four targets.

```java
MethodTest value = api.createMethodTest(40);
try {
    value.add(2);
    return value.value();
} finally {
    value.dispose();
}
```

All launchers wait for the library to load before calling the portable checks. The [Java example entry point](../examples/TestLib/app/core/src/main/java/demo/game/TestLibApp.java) reports the result or propagates the failure to its launcher.

Java applications use `com.github.xpenatan.jparser.loader.JParserLibraryLoader`. Native `load(name)` completes after the named binding is ready or throws the load error. Native `loadAsync(name, ready, failed)` invokes one callback on a worker thread. The game constructs its facade after loading. Android JNI opens the packaged shared library by name. iOS JNI checks the symbols linked into the application. The optional TeaVM Java adapter uses `loadAsync`, which completes on the browser event loop. Calling `load(name)` on web throws `UnsupportedOperationException`. Mobile packaging is deferred. [Android JNI library loading](https://developer.android.com/ndk/guides/jni-tips#native-libraries) · [RoboVM iOS platform identifiers](https://github.com/MobiVM/robovm/blob/master/compiler/vm/rt/robovm/java_lang_System.c)

## Build and run commands

`:verifyExamples` runs the three examples on desktop and in Chromium. The integration suite also starts FFM in a fresh JVM with an incomplete or incompatible SDK, checks the exit status and diagnostic, and tests a missing native library in the browser. JUnit covers the Java Builder SDK in `:jParser:gen:gen-build-tool:test`.

Run [BuildLib](../examples/TestLib/lib/builder/src/main/java/demo/testlib/build/BuildLib.java) from `examples/TestLib/lib/builder` with the Java Builder SDK on the classpath. For a prebuilt desktop engine, pass the installation path to `BuildLib.main` or use `-PtestlibEngine=<installation>` with a Gradle backend build. `:gradle-plugin:verifyStandaloneBuilder` stages the Maven SDK and runs the Java entry points without Kotlin on the classpath. It compares the resolved targets, native inputs, archive entries, manifests and generated source trees with the Gradle build. `:gradle-plugin:verifyPrebuiltInputs` also runs the standalone builder using just TestLib's IDL and the prebuilt engine installation.

Run one builder command from the checkout root for the desired output. Each build includes generation, Java compilation and native packaging. Stage Maven publications with the corresponding `jni_stage`, `ffm_stage`, `cpp_stage` or `web_stage` task.

```powershell
.\gradlew.bat :examples:TestLib:lib:builder:jni_windows_x64_release
.\gradlew.bat :examples:TestLib:lib:builder:ffm_windows_x64_release
.\gradlew.bat :examples:TestLib:lib:builder:cpp_windows_x64_release_static
.\gradlew.bat :examples:TestLib:lib:builder:web_wasm_release
.\gradlew.bat :examples:TestLib:lib:builder:cpp_web_release_static
.\gradlew.bat :examples:TestLib:lib:builder:jni_stage
```

Each launcher builds the library inputs it needs and runs the game in the same Gradle invocation.

```powershell
.\gradlew.bat :examples:TestLib:app:platform:desktop:jni:run
.\gradlew.bat :examples:TestLib:app:platform:desktop:ffm:run
.\gradlew.bat :examples:TestLib:app:platform:desktop:cpp:runJNativeStatic
.\gradlew.bat :examples:TestLib:app:platform:desktop:cpp:runJNativeShared
.\gradlew.bat :examples:TestLib:app:platform:web:js:run
.\gradlew.bat :examples:TestLib:app:platform:web:wasm:run
```

The plugin integration tasks `:gradle-plugin:verifyIsolatedJNativeStatic` and `:gradle-plugin:verifyIsolatedJNativeShared` exercise static and shared native SDK linkage in a disposable consumer. [TestLib C++ launcher](../examples/TestLib/app/platform/desktop/cpp/src/main/java/demo/game/CppMain.java)

To stage JNI for all four SharedLib libraries, run `./gradlew -p examples/SharedLib jni_stage`. To stage JNI for the core and label libraries only, run `./gradlew :examples:SharedLib:libA:builder:jni_stage :examples:SharedLib:libD:builder:jni_stage`.

## Binding

A **binding** is the comment block above a Java method with a heading such as `/*[-JS;-NATIVE]`. A library author can supply it in base Java. For every native method generated from WebIDL, jParser writes the selected binding above the generated method and its annotations. The generated file lets the author inspect the native body or direct import used by that target.

For example, TestLib’s generated web adapter contains this declaration.

```java
/*[-JS;-NATIVE]
    return module._jp_testlib_v1_methodtest_add(BigInt(self), delta);
*/
@JSBody(params = {"module", "self", "delta"}, script = "return module._jp_testlib_v1_methodtest_add(BigInt(self), delta);")
private static native int nMethodTestAddJs(JSObject module, String self, int delta);
```

ManualLib sets `nativeHeader.set("math/math.h")` once in its builder. jParser includes that header at the top of the generated C and C++ sources. The integer overload of `ManualMath.sum` needs only its implementation in base Java.

```java
/*[-C;-NATIVE]
    return jp_manual_v1_native_sum(left, right);
*/
static native int sum(int left, int right);
```

JNI, FFM, web (Wasm) and jNative all target the same generated C export. Its only statement forwards the arguments to the upstream function. The `long` overload uses its Java body.

When a class needs additional headers, put a `[-C;-INCLUDE]` or `[-CPP;-INCLUDE]` block at the top of the base class, immediately before the class declaration or before its first member. For example, a binding that calls the C library function `abs` can declare its header once.

```java
final class Numbers {
    /*[-C;-INCLUDE]
        #include <stdlib.h>
    */

    /*[-C;-NATIVE]
        return abs(value);
    */
    static native int absolute(int value);
}
```

Each include block accepts one literal `#include <...>` or `#include "..."` per line. jParser collects the headers for each language and emits each distinct include once in declaration order before the functions. When `nativeHeader` names a C++-only header and the library also has C bodies, set `nativeCHeader` to the library’s C-compatible header. The Builder API exposes the same override through `nativeCHeader(String)`.

When an operation needs custom native code, put a heading immediately before its method in `lib/base/src/main/java`. The first token names the language. For example, ManualLib extracts the major version from the packed integer in C:

```java
/*[-C;-NATIVE]
    return (jp_manual_v1_packed_version() >> 16) & 0xff;
*/
```

| Native heading | What happens during the build |
|---|---|
| `[-C;-NATIVE]` | The C compiler builds the authored body directly in the exported function in `abi/src/<library>_bindings.c`. The caller uses the C result directly. For a WebIDL `Status`-annotated method, Java throws `JParserException` when the returned status is nonzero. |
| `[-CPP;-NATIVE]` | The body goes into the exported function in `abi/src/<library>.cpp`, with the configured upstream header in scope. The function uses C linkage and the facade handles C++ exceptions. |
| `[-JS;-NATIVE]` | The web generator puts the body into a TeaVM `@JSBody`. `[MODULE]` refers to the loaded Emscripten module. This override is available to Java consumers of the generated adapter. |

Choose one C or C++ body per operation. JNI calls its exported symbol, FFM binds that symbol, and jNative imports it from the static or shared SDK. Emscripten compiles the same implementation to Wasm. The default web adapter calls the corresponding native export. An optional JS block overrides that call for the browser. A method with only a JS block can use an ordinary Java method body as its shared fallback on the other backends. TeaVM C remains deferred.

Bodies use the generated ABI signature. Instance methods receive `self` as a handle. C code can call functions declared in the generated ABI header, including functions mapped with `bindSymbol`. C++ code can also use the upstream C++ types. When a base method has a Java body, a matching native implementation takes precedence over that Java fallback. Backend-specific commands edit the selected adapter’s Java source.

The error convention comes from the binding declaration. Generated C++ wrappers catch exceptions, record failures in a thread-local slot, and the Java facade reads that slot after the call. Authored C bodies use their own return convention. A C body calling a fallible C++ wrapper must consume and translate its error explicitly, for example by returning a nonzero status from a `Status`-annotated binding.

The base Java reader identifies overloads by their full method signature. `-NATIVE` supplies the native body, `-REPLACE_BLOCK` replaces a Java method body, and `-REPLACE` supplies a target-local declaration. `-ADD` and `-ADD_RAW` add helpers. `-REMOVE` applies to a private helper. The builder can use `bindSymbol` for an existing exported C function. An unattached directive, conflicting replacement or removal of a public operation is diagnosed at its source. [Manual base methods](../examples/ManualLib/lib/base/src/main/java/demo/manual/ManualMath.java) · [Manual symbol bindings](../examples/ManualLib/lib/builder/build.gradle.kts)

Generated headings describe the code at that call site. JNI shows its C++ bridge, FFM shows Java lookup and invocation code under `[-JAVA;-DOWNCALL]`, and web shows the actual JavaScript. jNative shows a C declaration for a direct import or C++ when an adapter is needed. The shared implementation lives in the library’s generated ABI sources and in the `abi/` directory of each adapter’s sources JAR. Recipes record typed callbacks, enum constants, native reference semantics, hook names for overloaded methods, C and C++ includes, and the C error convention. `:gradle-plugin:verifyBindingHeadings` reads the written files and compares them with the emitted bridge, SDK declaration or script. Its game check also exercises mismatched arguments and symbols. [Binding verifier](../jParser/gen/gen-core/src/main/java/com/github/xpenatan/jparser/generator/BindingVerifier.java)

## How each target calls native code

### JNI

The library builder compiles the generated Java native declarations and a C++ JNI bridge. The JVM launcher compiles against `testlib-jni`. The default runtime JAR supplies one host binary containing the JNI bridge and C ABI. Calling `add` crosses the JNI entry point, which passes the handle and delta to `jp_testlib_v1_methodtest_add`. The portable wrapper converts a failing status into a Java exception. [JNI generator](../jParser/gen/gen-jni/src/main/java/com/github/xpenatan/jparser/jni/JniGenerator.java)

#### ManualLib JNI modules

ManualLib generates its reusable JNI implementation in `examples/ManualLib/lib/bindings/jni`. The builder reads the binding headings in `ManualMath.java` and writes the concrete API and `natives/ManualNatives.java` under `bindings/jni/src/main/java/demo/manual/`. The builder’s `jni_windows_x64_release` task produces `manual-jni-0.1.0.jar` and its host classifier. [Library builder](../examples/ManualLib/lib/builder/build.gradle.kts) · [Handwritten bindings](../examples/ManualLib/lib/base/src/main/java/demo/manual/ManualMath.java) · [JNI binding module](../examples/ManualLib/lib/bindings/jni/build.gradle.kts)

The ManualLib launcher uses the `manual-jni` binding JAR. Its default runtime adds the host classifier with `manual.dll` on Windows. Combined mode supplies the native methods from the game binary. [JNI launcher](../examples/ManualLib/app/platform/desktop/jni/build.gradle.kts)

```powershell
.\gradlew.bat :examples:ManualLib:lib:builder:jni_windows_x64_release
.\gradlew.bat :examples:ManualLib:app:platform:desktop:jni:run
```

### FFM

The library builds the FFM adapter for Java 22 or later. It loads the shared library and looks up its exported C symbols. For TestLib’s `add`, the adapter caches a downcall handle with `FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_INT)`. The launcher enables native access. Calls go through the C ABI directly. [FFM generator](../jParser/gen/gen-ffm/src/main/java/com/github/xpenatan/jparser/ffm/FfmGenerator.java)

### Browser JavaScript and WebAssembly

Both TeaVM launchers use the same [index.html and main.js](../examples/TestLib/app/core/src/main/resources). Each launcher sets `data-app` on the page during assembly. `web/js` runs `application.js` and `web/wasm` runs `application.wasm` with the TeaVM Wasm GC runtime. Both load `testlib.wasm` through the Emscripten glue in `testlib.js`. Adding `?smoke` exercises a direct JavaScript call separately. The browser checks verify that blocking the native Wasm file causes the app to report failure.

The `web/cpp` launcher gives the `web-static` SDK and imports to the app’s jNative compiler. This path uses Emscripten threads and native Wasm exceptions. Serve the page with `Cross-Origin-Opener-Policy: same-origin` and `Cross-Origin-Embedder-Policy: require-corp`. The [browser check](../checks/src/main/java/demo/tools/BrowserCheck.java) configures those headers and verifies both a successful run and failure with the native binary missing.

### Android and iOS

The Android JNI launchers select the `android-<abi>` classifier and keep Android build outputs separate for each ABI. The [binary check](../checks/src/main/java/demo/tools/AndroidBinaryCheck.java) verifies the ELF class and machine type in the C++ executable and every shared library inside the APK. [AndroidCheck](../checks/src/main/java/demo/tools/AndroidCheck.java) installs the APK, starts the activity with a unique run ID and accepts only its fresh logcat result. The Android C++ launchers link the SDK for the same ABI and [run the executable through adb](../examples/TestLib/app/platform/android/cpp/build.gradle.kts).

iOS uses the C++ static SDK. The simulator launches each executable with `xcrun simctl spawn`. The device target links an unsigned program with the iPhone SDK. See [the mobile commands](../README.md#android) and [CI workflow](../.github/workflows/build_and_upload.yml).

### jNative

1. The library builder publishes the portable Java API (`core` by default). It embeds a marker with the library identity and metadata coordinates. It also produces the `testlib-recipe` JAR and native SDKs for the chosen platform and linkage.
2. The [C++ launcher](../examples/TestLib/app/platform/desktop/cpp/build.gradle.kts) asks the Java Builder to verify the binding metadata and prepare the selected SDK for jNative. The launcher owns those tasks.
3. The app chooses its entry point and compiler version, passes the generated inputs to jNative and packages the result. CMake links its executable against the selected static or shared libraries.

| Launcher task | Output | Used by the app |
| --- | --- | --- |
| `generateJNativeBindings` | `build/generated/jparser/jnative/` | Compile `java/`, pass the headers in `native/` to `nativeFile` and each line of `exports.txt` to `exportClass`. The list is empty for libraries without callbacks. |
| `prepareJNativeStaticSdk` | `build/jparser/static/` | Use `generator.txt` and `jparser.cmake` to link the SDK archives. |
| `prepareJNativeSharedSdk` | `build/jparser/shared/` | Use the same generator and CMake inputs, and distribute the contents of `runtime/` beside the executable. |
| `prepareJNativeWebStaticSdk` | `build/jparser/web_static/` | Supply the Emscripten archive and required final-link flags to the app’s jNative build. |

`GameBuilder.cppVariants(platform, requested, linkage)` validates the requested SDK variants and per-library linkage before dependency resolution. The example SDK tasks depend on binding generation. For mixed links, include the prepared `runtime/` directory's contents even when the default is static.

The app sets its entry point with `NativeBuilder.mainClass(...)` and configures CMake options and output paths on `NativeBuilder`. The [Java Builder example](#builder-sdk) shows how to pass the generated bindings and prepared SDK to jNative.

The recipe is serialized **build output**. It records the operation’s Java signature, C symbol, ownership rules, selected binding bodies and source locations. A library’s normal source tree contains the builder, IDL or base Java and its native sources or binaries. Framework and game authors can inspect the generated recipe for diagnostics. [C++ launcher](../examples/TestLib/app/platform/desktop/cpp/build.gradle.kts) · [jNative generator](../jParser/gen/gen-jnative/src/main/java/com/github/xpenatan/jparser/jnative/JNativeGenerator.java)

## Source builds and prebuilt libraries

For a **published library**, the game resolves the API, generated recipe and SDKs from Maven. For TestLib on Windows x64 the release variants include `testlib-native-windows-x86_64-static` and `testlib-native-windows-x86_64-shared`. Additional named builds carry a configuration suffix. A static archive is a link input. A Windows shared SDK carries the import library used by the linker and the DLL used at runtime.

For Android, iOS and Emscripten, the C++ launcher depends directly on the binding project, such as `implementation(project(":examples:TestLib:lib:bindings:cpp"))`. The example build selects the `<target>-static` variant in that module. [Packaging and classifier selection](native-packaging.md#linking-a-c-executable)

The example apps reference the library core and bindings directly. The checkout also resolves generated recipe and SDK dependencies locally. Only isolated Maven consumer checks replace the example project references with published coordinates. [Example project dependencies](../buildSrc/src/main/kotlin/com/github/xpenatan/jparser/verification/ExampleProjects.kt)

For a **library in a separate source checkout**, the game includes that external build and substitutes the Maven API dependency with its `:core` project. The source integration check requests recipes and SDKs from the included build’s `:builder` tasks. Editing `MethodTest.cpp` rebuilds the native binary. Changing only a C or C++ body rebuilds the native SDK. The game adapter can stay byte-identical while its imported signature stays the same. [External consumption tests](../buildSrc/src/main/kotlin/com/github/xpenatan/jparser/verification/ConsumerChecks.kt)

```powershell
.\gradlew.bat :gradle-plugin:verifyJNativeStaticFromSource
.\gradlew.bat :gradle-plugin:verifyJNativeSharedFromSource
```

For an **upstream binary**, the library builder calls `prebuilt(platform, variant, binary, headers, importLibrary)`. The import library is optional on platforms where the linker uses the shared binary itself. The package still needs declarations for the calls it exposes. The [TestLib builder](../examples/TestLib/lib/builder/build.gradle.kts) accepts `-PtestlibEngine=<SDK directory>` for both variants. Run `:gradle-plugin:verifyPrebuiltInputs` to build the [upstream library](../examples/TestLib/lib/builder/src/main/cpp/engine/CMakeLists.txt) and exercise its static and shared packages.

## Native libraries that depend on other libraries

SharedLib places the app and its libraries in sibling directories. Each library has its own `base`, `builder`, `core` and named target projects.

```text
examples/SharedLib/
  app/      game core and platform launchers
  libA/     corelib, owns native State
  libB/     writer, links to libA
  libC/     reader, links to libA
  libD/     label, an independent native library
```

The writer in `libB` includes the header from `libA` and operates on its state. The writer’s builder declares the native dependency and the imported Java type. [Writer builder](../examples/SharedLib/libB/builder/build.gradle.kts)

```kotlin
nativeDependency("corelib", "example.shared:corelib-core:0.1.0", "1", "any")
importType("corelib", "State", "demo.shared.corelib.State")
webHost.set("corelib")
```

The native build links the extension to the core SDK. Shared builds load the core first. Static builds resolve both archives into the executable. The Wasm core sets `webMain`, and extensions use its Emscripten memory and function table. Both TeaVM launchers attach the same Wasm side modules to the host. The check inspects the extension archives, DLL imports and the final link map, and opens an extension with a deliberately incompatible core. [Core builder](../examples/SharedLib/libA/builder/build.gradle.kts) · [Shared game](../examples/SharedLib/app/core/src/main/java/demo/game/Game.java)

The same Java adapters can load per-library binaries or one combined binary. The game selects the form through the Java Builder. [Java bindings and native distribution](native-packaging.md)

## Shared native buffers

A generated object extends `com.github.xpenatan.jparser.api.NativeObject`. Its handle identifies a particular C++ object. Only the producer can describe the data behind that object. A pointer to a vector and a pointer to its first element have different meanings.

### Declaring a buffer

```webidl
interface State {
    void State(long initial);
    any data(); //[-BUFFER=write, -COUNT=byteCount, -ELEMENT=uint8_t]
    long byteCount();
    void resizeBytes(long size); //[-INVALIDATE_BUFFERS]
};

interface Writer {
    static any stamp(any data, long size); //[-BUFFER=data, -LENGTH=size, -ACCESS=write]
};

interface Reader {
    static long firstByte(any data, long size); //[-BUFFER=data, -LENGTH=size, -ACCESS=read]
};
```

The producer comment belongs on a pointer-returning instance method or readable attribute. Specify `read` or `write`, the parameterless count method and the C++ element type. The native query reads the data pointer and calculates the byte extent using `sizeof` and checked multiplication in the same call. For `readonly attribute any Data`, use the generated `getDataBuffer()`. For `any data()`, use `dataBuffer()`. The raw pointer getters remain available. An unannotated `any` or `VoidPtr` stays a raw pointer.

In a consumer comment, specify the pointer and length parameter names. `ACCESS=read` accepts either kind of view. `ACCESS=write` requires a writable one. The overload replaces the pointer with a `NativeBuffer`, omits the length parameter and checks that its byte count fits the native argument. The original raw signature is still available. The adapter holds a lease while invoking it and releases the lease even if the call throws.

```java
var state = core.create(0);
try {
    var bytes = state.dataBuffer();
    var part = bytes.slice(4, 4);
    writer.stamp(part);
    int value = reader.firstByte(part.asReadOnly());
    state.resizeBytes(32); // Both views have expired.
} finally {
    state.dispose();
}
```

All offsets and lengths use bytes. `slice` and `asReadOnly` share storage. `close()`, manual reset, or a marked mutation invalidates buffer views created through that wrapper. Invalidate buffers obtained through other aliases separately before resizing or freeing storage. Call `native_invalidateBuffers()` before an external change such as starting the next frame. A live lease prevents invalidation. If external code frees or replaces the storage without notifying the binding, Java cannot detect the change. Pass a view only to synchronous code that respects its range. A deferred consumer must keep the storage pinned until completion or take a copy.

### Shared allocation and memory identity

```java
try (var p = core.memory().float3(1, 2, 3);
     var values = core.memory().floats(3);
     var text = core.memory().string("mesh")) {
    values.set(0, p.x());
    values.set(1, p.y());
    values.set(2, p.z());
    NativeBuffer xyz = values.bytes();
}
```

`api-core` owns the Java helper types. The factory selects the allocator used for growth and disposal, even across different DLLs. Arrays zero-initialize new elements. Strings store UTF-8 followed by a zero byte. The shared native memory implementation uses the binding's versioned C bridge. The Java SDK and plugin expose `api-core` transitively. There is no copy of the helper classes in a binding JAR.

JNI and FFM in the same process can exchange buffers. jNative libraries in a single executable can do the same. The Emscripten loader assigns each main module a memory identity and propagates it to side modules. A separate instance such as SharedLib's label library cannot use a foreign Wasm offset. Call `a.memory().sharesMemoryWith(b.memory())` to check compatibility. The browser binding passes offsets directly without caching typed-array views across memory growth.

## Ownership and compatibility

Only an owning wrapper deletes the native object. References and `native_copy()` aliases store an address. Keep the native object alive until you finish using all references. `isDisposed()` only reports whether that particular wrapper has been cleared. jParser transfers UTF-8 with an explicit byte count. A native C-string signature reads through the first zero byte. A writable buffer uses its current position and remaining bytes. TestLib declares `/* @jparser MinBytes=3 */` on `Transfers.fill`. Its game checks that the binding rejects read-only and undersized buffers. [TestLib WebIDL](../examples/TestLib/lib/builder/src/main/cpp/TestLib.idl) · [Buffer scenarios](../examples/TestLib/app/core/src/main/java/demo/game/scenarios/TransferCalls.java)

A retained listener stays reachable until replacement, unregistration and completion of outstanding native calls. JNI uses a global reference, FFM a shared upcall arena, web a function-table entry, and jNative a retained handle. TestLib attaches listeners to two independent native objects and checks that closing one leaves the other listener active. Desktop builds invoke the listener on a native worker thread and join it before returning. The single-threaded browser build invokes it on the calling thread. [Callback scenarios](../examples/TestLib/app/core/src/main/java/demo/game/scenarios/CallbackCalls.java)

The recipe schema, Java API signature and native ABI fingerprint cover different compatibility boundaries. The SDK also identifies its host platform, linkage, build configuration, compiler and runtime. The game checks these before using the selected SDK. Tool snapshots retain the `<commit-hash>-SNAPSHOT` version. `:verifyJParser` exercises the examples, prebuilt and source builds, static and shared C++ executables, and isolated Maven consumers. TeaVM C is deferred. [Verification tasks](../README.md#verify-the-checkout)

## External library use cases

These libraries are candidates for integration once the API stabilizes. Checkout paths below are relative to `E:\Dev\Projects\java\`. The executable examples in this repository qualify the mechanisms used by these cases.

| Checkout | Candidate integration |
|---|---|
| `jImGui` | Publish one ImGui core. Load an extension against that core and pass the same native context between them. SharedLib demonstrates this arrangement. |
| `jJolt` | Package a native Jolt build and its headers. A JVM physics tool opens its published binding and a jNative game links the matching native SDK. |
| `jLua` | Keep the Lua VM and its public Java API in the library. A game that registers a Java callback needs the callback bridge for its launcher. |
| `jBox2D` | Keep the library’s Java core coordinates and let the game select its Box2D binary. |
| `jBox3D` | Bind the physics library in its own builder. A desktop game can use the Java API with the JVM adapter or a statically linked native executable. |
| `jWebGPU` | Keep browser-specific JavaScript in the web binding. A desktop game needs the recipe and a compatible native WebGPU implementation and headers. |
