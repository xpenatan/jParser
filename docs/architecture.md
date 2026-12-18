# jParser 2.0 architecture

A library author describes the native API in WebIDL, in Java methods under `base`, or in both. The library’s `Builder` reads those sources and generates the Java API, JNI and FFM bindings for the JVM, the optional Java web binding and the C++ bindings for jNative. A Java program can call the SDK directly. Both jParser Gradle plugins use that SDK. A jNative game uses the library-generated imports and a loader for its final set of linked libraries.

## Contents

1. [Comparing jParser versions](#comparing-jparser-versions)
2. [Tool, library and game projects](#project-structures)
   - [Tool module responsibilities](#tool-module-responsibilities)
   - [Builder SDK](#builder-sdk)
   - [Gradle integration](#gradle-integration)
   - [Library modules](#the-testlib-library) and [game modules](#the-example-game)
   - [Example libraries](#example-libraries)
3. [TestLib from C++ to Java](#testlib-from-c-to-java)
4. [Build and run commands](#build-and-run-commands)
5. [Binding](#binding)
6. [JNI, FFM, TeaVM web and jNative](#how-each-target-calls-native-code)
7. [Source builds and prebuilt libraries](#source-builds-and-prebuilt-libraries)
8. [Native libraries that depend on other libraries](#native-libraries-that-depend-on-other-libraries)
   - [Java bindings and native distribution](native-packaging.md)
9. [Ownership and compatibility](#ownership-and-compatibility)
10. [External library use cases](#external-library-use-cases)

## Comparing jParser versions

| What you work on | 1.x | 2.0 |
|---|---|---|
| The tool | Generators under `jParser/gen/gen-*`, runtimes under `jParser/runtime` and a Gradle plugin | `gen-jnative` generates a Java binding and native import header for the jNative compiler. The library builder generates per-library imports. The game builder assembles them with a loader for the linked libraries. |
| The library builder | TestLib uses a Java `BuildLib` in `lib/builder`. jBox2D uses a `jParser { ... }` block in its builder’s Gradle file | TestLib’s Java `BuildLib` uses `Builder.library(...)`. Its Gradle `jParser { ... }` block configures the same SDK. The new API has its own method signatures |
| The binding inputs | WebIDL, handwritten target blocks in base Java, or both | WebIDL and base Java can be combined. Native bodies select C, C++ or JavaScript. The builder discovers `src/main/cpp/<libName>.idl` when present and reads `../base/src/main/java` |
| Native compilation | Java build targets collect source files and pass `cppFlags` and `linkerFlags` directly to the toolchain | The Java Builder writes a per-variant CMake project from the selected source roots, filters, macros and flags. It can export the project on its own or compile and package the SDK. A library can also supply an upstream CMake target. |
| Common Java classes | The generator writes into the core module’s `src/main/java` | The Builder and Gradle plugin write the common API directly into the core module’s `src/main/java`. Gradle compiles that directory into the library’s core JAR. |
| Target Java classes | JNI, FFM and TeaVM web generate Java adapters | The example modules own JNI and FFM sources. The optional TeaVM adapter builds separately from the Emscripten modules. |
| Library target projects | A shared Java core plus platform modules with library-prefixed names | Each library owns its platform classifiers in `bindings/{jni,ffm,web,cpp}`. Maven artifact IDs carry the library name. |
| The game | `app/core` holds portable code. Each project under `app/platforms` selects its binding | Launchers use the singular `app/platform` directory. Desktop JNI and FFM run in the terminal. Each web example loads Emscripten output from handwritten JavaScript and reports its result in the browser console. |
| Publication | Libraries publish the ready-made target bindings they support | JVM and browser bindings stay with the library. The builder also publishes a recipe and selected native SDKs for jNative |

The layout follows two existing authoring styles. TestLib now demonstrates both the Java SDK and the Kotlin DSL. The 2.0 WebIDL reader implements the subset exercised below. A 1.x binding using additional IDL syntax or build options needs a compatibility check. [1.x TestLib](https://github.com/xpenatan/jParser/tree/f8553dab60409885ec082231abb75c95a56284f9/examples/TestLib) · [2.0 Builder API](../jParser/gen/gen-build-tool/src/main/java/com/github/xpenatan/jparser/builder/Builder.java)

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
    src/verification/            browser, C ABI and WebIDL checks
    src/standalone/              Java checks that consume the staged SDK
  examples/
    tools/jnative/               Java build program shared by the C++ launchers
    TestLib/                     WebIDL types, calls and lifetime scenarios
    SharedLib/                   native extensions sharing one core library
    ManualLib/                   handwritten binding headings without WebIDL
```

The root settings register the tools and three examples in one build. Below the checkout root, only leaf modules have build scripts. For example, `examples/SharedLib/libB/builder/build.gradle.kts` configures the writer bindings, and `examples/SharedLib/app/platform/desktop/jni/build.gradle.kts` runs the JNI game. Version 1.x also contains mobile launchers, TeaVM C modules and a benchmark. [Root settings](../settings.gradle.kts)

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
| `gen/gen-build-tool` | Owns the public `Builder` API. Coordinates all four generators, native library builds, artifact layouts, SDK checks and link inputs. | Java build programs and both Gradle plugins call this SDK. |
| `loader/loader-core` | Resolves logical library names for JNI and FFM, extracts native binaries from resources and loads prerequisites before dependants. | The JVM runtime calls it when a JNI or FFM adapter opens a library. |
| `loader/loader-web` | Implements the common loader on TeaVM and provides the JavaScript template for opening Emscripten modules, checking their ABI and attaching Wasm extensions to their host. | `gen-web` fills in the template at build time. The resulting loader runs in the browser. |
| `runtime/core` | Publishes the `jvm` artifact with `NativeLibraries.load()` and `NativeLibraries.platform()`. | Generated JVM adapters call these entry points. The runtime delegates loading to `loader-core` and host identification to `api-core`. |

For TestLib, the library build runs `gen-idl` and `gen-core` before its four target generators. A jNative game resolves the API and recipe and assembles the per-library imports. [Library generation task](../gradle-plugin/src/main/kotlin/com/github/xpenatan/jparser/gradle/GenerateBindings.kt) · [Game generation task](../gradle-plugin/src/main/kotlin/com/github/xpenatan/jparser/gradle/GenerateGameBindings.kt) · [Declaration matching](../jParser/gen/gen-idl/src/main/java/com/github/xpenatan/jparser/model/BindingDeclarations.java) · [Heading checks](../jParser/gen/gen-core/src/main/java/com/github/xpenatan/jparser/generator/verification)

### WebIDL model

`IdlParser.parse(path)` returns an `IdlFile`. Its `classes()` and `enums()` expose the declarations as written. Each `IdlClass` exposes `constructors()`, `methods()`, and `attributes()`. Use `members()` to visit all three in source order. Parameters retain their WebIDL type, optionality and extended attributes. A JSImplementation callback interface and a projected transfer interface retain their own members. [Parser](../jParser/gen/gen-idl/src/main/java/com/github/xpenatan/jparser/idl/IdlParser.java) · [Java model classes](../jParser/gen/gen-idl/src/main/java/com/github/xpenatan/jparser/idl/model)

For example, TestLib's `SampleValue.number` is one `IdlAttribute`, and its named constructor is one `IdlConstructor` with an optional second parameter. During binding resolution the attribute produces getter and setter operations and the constructor produces two callable signatures. The core and platform generators consume the resulting recipe. Emscripten receives the authored source plus the selected SDK interface declarations. [TestLib WebIDL](../examples/TestLib/lib/builder/src/main/cpp/TestLib.idl) · [Binding resolution](../jParser/gen/gen-idl/src/main/java/com/github/xpenatan/jparser/model/IdlBindings.java)

### Builder SDK

All generator modules, including `gen-build` and `gen-build-tool`, are implemented in Java. The example build programs, games and launchers are also Java. Kotlin is used for the Gradle scripts and plugin implementation. A Java application can use the Builder SDK without the Gradle plugin or Kotlin runtime.

Use `com.github.xpenatan.jParser:gen-build-tool:<commit>-SNAPSHOT` on the classpath of the program that builds the library or game. The SDK runs on Java 17 or later. Compiling a generated FFM adapter requires JDK 22 or later. CMake and a host compiler build native variants. The web variant also uses Emscripten. [SDK module](../jParser/gen/gen-build-tool/build.gradle.kts)

**Library author.** Run this Java code in TestLib’s `lib/builder` directory. Paths passed to `Builder` resolve against that directory. TestLib explicitly selects `src/main/cpp/TestLib.idl`. The default location for optional base Java methods is `../base/src/main/java`. The SDK accepts the same symbol mappings, target headings, native prerequisites and prebuilt inputs as the Kotlin DSL.

```java
Builder testlib = Builder.library(new File("."), "testlib", "demo.testlib", "testlib/TestLib.hpp")
        .facadeName("TestLib")
        .idlFile(new File("src/main/cpp/TestLib.idl"))
        .publication("example.testlib", "core", "0.1.0")
        .cppSource(new File("src/main/cpp/source/TestLib"))
        .nativeBuild(builds -> {
            builds.common(options -> {
                options.addCppSource(new File("src/main/cpp/source/extensions"));
                options.cppInclude("src/**", "validation/**/*.cpp", "validation/**/*.cc");
                options.cppExclude("**/benchmarks/**");
                options.define("TESTLIB_ENABLE_VALIDATION", "1");
            });
            builds.platform("web", options -> options.cppFlags("-Wall"));
            builds.variant(NativeVariant.WEB, options -> options.linkerFlags("-sASSERTIONS=1"));
        })
        .buildDirectory(new File("build/standalone"));

File installed = testlib.buildNative(NativeVariant.STATIC);
LibraryArtifacts artifacts = testlib.artifacts();
File apiClasses = artifacts.compileApi(new File("build/standalone/classes/api"));
artifacts.api(List.of(apiClasses)).write(new File("build/standalone/core.jar"));
artifacts.recipe().write(new File("build/standalone/testlib-recipe.jar"));
String classifier = LibraryBackend.CPP.nativeClassifier(NativeVariant.STATIC, Builder.hostPlatform());
artifacts.nativePackage(LibraryBackend.CPP, NativeVariant.STATIC, installed)
        .write(new File("build/standalone/testlib-cpp-0.1.0-" + classifier + ".jar"));
```

`generate()` writes the portable API and marker, C ABI, recipe and sources for the JNI, FFM, web and C++ bindings. It verifies their heading bindings. `artifacts.sources(backend)` packages the generated Java and native sources for inspection. `LibraryBindings.verify(generated, sourceJars)` checks the archived sources and their heading bindings. `buildNative(variant)` also runs generation and compiles the selected native variant. For multiple variants, a build tool can generate once and run each `nativeBuild(variant).build(...)` against that output. Each variant has its own CMake work directory. Use dedicated output directories because a successful build replaces the previous contents. [TestLib Java entry point](../examples/TestLib/lib/builder/src/main/java/demo/testlib/build/BuildLib.java) · [Builder](../jParser/gen/gen-build-tool/src/main/java/com/github/xpenatan/jparser/builder/Builder.java)

| Library output | Direct SDK call |
|---|---|
| Configured CMake project for a native variant | `File project = testlib.generateCMake(NativeVariant.STATIC);` returns the CMake source directory after writing bindings and project files. The overload accepting dependency SDK archives takes the same inputs as `buildNative`. |
| JNI or FFM adapter | Compile the Java bindings with `compileAdapter(...)` and package their classes with `adapter(backend, classes)`. Build the host library with `NativeVariant.SHARED`. Write `nativePackage(backend, NativeVariant.SHARED, installed)` to the JAR named with `backend.nativeClassifier(NativeVariant.SHARED, platform)`. |
| TeaVM web adapter | Compile `LibraryBackend.WEB` with `loader-web` and the TeaVM JSO dependencies. `adapter(WEB, classes)` packages the Java classes. Build `NativeVariant.WEB` and package the JS/Wasm separately with `webResources(installed)`. TeaVM then compiles the game. |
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
Path executable = app.build().executable();
```

The [app build](../examples/tools/jnative/src/main/java/demo/tools/BuildNativeApp.java) also supplies its toolchain flags and shared runtime directory. The [standalone Java check](../gradle-plugin/src/standalone/java/demo/game/StandaloneGame.java) uses the same build with the [Builder SDK](../jParser/gen/gen-build-tool/src/main/java/com/github/xpenatan/jparser/builder/game/GameBuilder.java) outside Gradle.

### Gradle integration

| Project | What it owns and who uses it |
|---|---|
| `gradle-plugin` | Adapts the Builder SDK to Gradle. The library plugin maps its Kotlin DSL to `Builder`, declares task inputs and outputs, wires Java source sets and publishes Maven variants. The consumer plugin resolves artifacts, attaches binding sources and prepares native link inputs. |
| `buildSrc` | Compiles the tool and plugin sources for use inside this checkout and configures the published SDK modules. |
| Root project | Configures EasyPublishing and exposes the checkout-wide build and verification commands. The Gradle plugin integration suite connects example Maven coordinates to the local projects. |
| `examples` and each example root | Group the library modules and game launchers. Each builder declares its Maven group. Each launcher owns the task that runs that platform. |

The two plugin entry points and their typed tasks live together under `gradle-plugin/src/main/kotlin`. [Library plugin](../gradle-plugin/src/main/kotlin/com.github.xpenatan.jParser.gradle.kts) · [Consumer plugin](../gradle-plugin/src/main/kotlin/com.github.xpenatan.jParser.consumer.gradle.kts) · [Checkout bootstrap](../buildSrc/build.gradle.kts)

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
    web/src/main/java/             optional Java web adapter
    cpp/src/main/java/             jNative imports
    web/build/emscripten/web_js/lib/         testlib.js
    web/build/emscripten/web_wasm/lib/       testlib.js and testlib.wasm
```

These module roles apply to TestLib, ManualLib and each library in SharedLib. For example, `libA/bindings/ffm` and `libB/bindings/ffm` produce `corelib-ffm` and `writer-ffm` respectively.

| Library module | What the library author or game gets from it |
|---|---|
| `base` | Handwritten Java declarations, language-based native bodies and Java adapter overrides. They can define the whole binding or override selected methods. TestLib uses WebIDL. ManualLib supplies all its declarations here. |
| `builder` | The library author configures the native source or prebuilt inputs, Java package and prerequisites here. Its tasks generate bindings and publish the API, adapters, recipe, headers and native SDKs. |
| `core` | Publishes compile-only declarations for the `TestLib` facade and types such as `MethodTest`. The marker in this JAR and in each platform JAR lets the game plugin discover the binding recipe. |
| `bindings/jni`, `bindings/ffm` | Compile the generated JNI and FFM implementations independently. [ManualLib example](#manuallib-jni-modules) |
| `bindings/web` | Publishes the Emscripten JS and Wasm classifiers and the optional Java adapter. |
| `bindings/cpp` | Packages the jNative imports, their C++ header and the classified host static archive and shared library. |

### Customizing the default layout

The example tree is the jParser 2.0 convention for a new project. Register the modules you use in `settings.gradle.kts`. With the default module names, the library’s `jParser` block needs no layout settings. Desktop launchers depend on the game core. Browser launchers depend on their native runtime artifacts. The consumer plugin runs in whichever launcher applies it.

```kotlin
include(":lib:base", ":lib:builder", ":lib:core")
include(":lib:bindings:jni", ":lib:bindings:ffm", ":lib:bindings:web", ":lib:bindings:cpp")
include(":app:core", ":app:platform:desktop:jni", ":app:platform:desktop:ffm", ":app:platform:desktop:cpp")
include(":app:platform:web:js", ":app:platform:web:wasm")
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

Each binding module sets `archiveClassifier` and the native file inputs on its own Gradle `Jar` tasks. Its consumable configurations expose those JARs to local projects. The producer includes the same configurations in the Maven publication. The plugin follows `bindings/<backend>` for Java sources and native packages. Set `emscriptenDirectory` in Gradle or `emscriptenDirectory(File)` in Java to relocate the two web installs. [TestLib builder](../examples/TestLib/lib/builder/build.gradle.kts)

A desktop JNI launcher can declare `implementation(project(":lib:bindings:jni"))` or `implementation("example.testlib:testlib-jni:0.1.0")`. The consumer plugin selects the Java binding and host native classifier at runtime. Combined launches select the Java binding and the game binary. Each library in a multi-library source build should have a distinct Gradle group.

A library can also apply the plugin in one Gradle project. In that layout `:generateBindings` writes the same outputs, `:jar` packages the portable API and `:jniJar`, `:ffmJar`, `:webJar` and `:cppJar` package the adapters. Separate target projects are an authoring choice. A library with several public modules can set `apiArtifact` to its existing Maven artifact name. The Gradle builder uses `project.group` as its default Maven group and falls back to the Java package when the group is empty.

### The example game

Each example owns its Java binding checks in `app/core`. `TestLibApp`, `ManualLibApp` and `SharedLibApp` expose `run()` and `runAsync()` for synchronous and callback-based loading. Desktop JNI and FFM return the check result as the process exit status. Each browser app owns a handwritten `main.js` that loads the Emscripten module and reports its result in the console.

```text
examples/TestLib/app/
  core/src/main/
    java/demo/game/
      Game.java        binding checks, also called by jNative
      TestLibApp.java  loads the library and reports the console result
    resources/{index.html,main.js}     shared browser entry point
  platform/
    desktop/
      ffm/         build.gradle.kts and FfmMain.java
      jni/         build.gradle.kts and JniMain.java
      cpp/         build.gradle.kts and CppMain.java
    web/
      js/          build.gradle.kts
      wasm/        build.gradle.kts
```

| Game module | What it does in TestLib |
|---|---|
| `app/core` | Holds `Game.verify(TestLib)` and `TestLibApp`. The application runs those checks when the library is ready and prints the result. |
| `app/platform/desktop/jni` | Starts `TestLibApp` with the JNI binding and native runtime JAR on the classpath. |
| `app/platform/desktop/ffm` | Starts the same application with the FFM module’s `TestLib`. |
| `app/platform/desktop/cpp` | Builds and runs `CppMain` with jNative and the static or shared TestLib SDK. |
| `app/platform/web/js` | `main.js` instantiates the Emscripten JavaScript library and checks a native export. |
| `app/platform/web/wasm` | `main.js` instantiates the library through the Emscripten glue, which fetches the native `.wasm`. |

The checkout resolves the game core’s Maven dependency to the local library project. A standalone game can resolve the same coordinate from Maven. [Game dependencies](../examples/TestLib/app/core/build.gradle.kts) · [JNI launcher](../examples/TestLib/app/platform/desktop/jni/src/main/java/demo/game/JniMain.java) · [FFM launcher](../examples/TestLib/app/platform/desktop/ffm/src/main/java/demo/game/FfmMain.java)

Each example has separate JNI, FFM and C++ launcher modules. They depend on the same app core. The [C++ launcher](../examples/TestLib/app/platform/desktop/cpp/build.gradle.kts) applies the jParser consumer plugin to attach the generated imports to `main`. Its `nativeBuilder` source set keeps the [shared build tool](../examples/tools/jnative/build.gradle.kts) on the host. Only the application classpath is translated. The app chooses its entry point and defines `runJNativeStatic` and `runJNativeShared`. A standalone app can supply its own build program or include the examples' tool as `:examples:tools:jnative`.

### Example libraries

| Native library project under `examples/` | What its game exercises |
|---|---|
| `TestLib/lib` | Exercises scalar input and return values, mixed arguments, overloaded methods and constructors, strings, buffers, object arguments, borrowed returns, native array accessors, callbacks and exceptions. |
| `ManualLib/lib` | Java methods define the binding without WebIDL. A C body calls the native sum. A C++ body checks arithmetic overflow and throws. A JS body customizes one browser call. |
| `SharedLib/libA` | `corelib` owns the native `State` and hosts the web extensions. |
| `SharedLib/libB` | `writer` depends on A and writes to its state. |
| `SharedLib/libC` | `reader` also depends on A. Reading B’s value through C checks that both extensions share one native core. |
| `SharedLib/libD` | `label` has independent state. The native launcher keeps it shared even when other libraries link statically. |

Run `:gradle-plugin:verifyTestLib` to run the Java binding checks on JNI and FFM and validate a native export on both web targets. On desktop the game core loads TestLib and passes the ready facade to `Game.verify`. The native code supplies the values and invokes the registered Java callbacks. [WebIDL declarations](../examples/TestLib/lib/builder/src/main/cpp/TestLib.idl) · [Shared game entry point](../examples/TestLib/app/core/src/main/java/demo/game/Game.java)

| Binding | What the game checks |
|---|---|
| Constructors, static and instance methods | Overloaded and optional arguments, signed and unsigned bit patterns, mixed numeric signatures, 64-bit precision and overloads whose native handle representations coincide. [Scalar calls](../examples/TestLib/app/core/src/main/java/demo/game/scenarios/ScalarCalls.java) · [Object calls](../examples/TestLib/app/core/src/main/java/demo/game/scenarios/ObjectCalls.java) |
| Strings, buffers and primitive arrays | UTF-8 with embedded NUL, writable buffer slices, read-only and undersized buffers, array copy-back, returned arrays and empty arrays. [Transfers](../examples/TestLib/app/core/src/main/java/demo/game/scenarios/TransferCalls.java) · [Arrays](../examples/TestLib/app/core/src/main/java/demo/game/scenarios/ArrayCalls.java) |
| Native objects and members | Nullable and opaque pointers, pointer identity, object-pointer array inputs, instance, static and read-only attributes, value copies, const references, borrowed results and all four arithmetic operators, their compound assignments and indexed access. [Object calls](../examples/TestLib/app/core/src/main/java/demo/game/scenarios/ObjectCalls.java) · [Member calls](../examples/TestLib/app/core/src/main/java/demo/game/scenarios/MemberCalls.java) |
| Enums | All three Java constants map to their signed, nonconsecutive C++ values and back. The game passes enums through a constructor, attribute, instance and static methods, and a callback. It checks that an undeclared native value raises an error and the next valid call succeeds. [Enum scenarios](../examples/TestLib/app/core/src/main/java/demo/game/scenarios/EnumCalls.java) |
| Typed callbacks | Native-to-Java calls with zero, one or multiple arguments, scalar, enum, pointer, string, buffer and array results, and borrowed object arguments. Nested invocation, exceptions and recovery exercise the callback lifetime. [Typed callbacks](../examples/TestLib/app/core/src/main/java/demo/game/scenarios/TypedCallbacks.java) |
| Retention and failure | Replacement and removal of listeners, independent registrations, worker delivery on desktop, native errors, integer overflow and use after close. [Listener lifecycle](../examples/TestLib/app/core/src/main/java/demo/game/scenarios/CallbackCalls.java) · [Handle checks](../examples/TestLib/app/core/src/main/java/demo/game/HandleContracts.java) |

**Emscripten WebIDL compatibility.** The upstream Binder takes one input IDL and one output basename. The Builder reads the library’s IDL to generate Java and the native ABI. It appends the SDK transfer interfaces the library uses to a build copy at `build/generated/jparser/webidl/library.idl`. Web and web-static builds pass this single file to `webidl_binder.py` and compile the resulting C++ glue against the SDK and library headers. TeaVM uses the jParser adapter. Run `:verifyWebIdl` to execute the upstream JavaScript glue with TestLib’s native library in Node. [Binder integration check](../gradle-plugin/src/verification/webidl/check.cjs) · [Emscripten WebIDL Binder](https://emscripten.org/docs/porting/connecting_cpp_and_javascript/WebIDL-Binder.html)

#### SDK transfer types

Use `DOMString` directly for native C strings. For example, TestLib declares `[Const] DOMString describe([Const] DOMString text, long index);` and jParser generates `String describe(String text, int index)`. The C++ method accepts and returns `const char*`. The input buffer is valid during the native call, and the bridge copies the returned UTF-8 text into the Java result. At this C boundary the first zero byte terminates the string. [Native method](../examples/TestLib/lib/builder/src/main/cpp/source/TestLib/include/testlib/MethodTest.hpp)

For a C++ method such as `std::string surround(const std::string& prefix, const std::string& text)`, write `[Value] static NativeText surround([Ref] NativeText prefix, [Ref] NativeText text);` in your library’s interface. Java sees `String surround(String prefix, String text)`, including text with embedded zero bytes. C++ code can use the matching standard library types directly or include `<jparser/NativeTypes.hpp>` and refer to names such as `jparser::NativeText` and `jparser::NativeWide`. The SDK installs the header and includes it in the library’s headers archive. [SDK header](../jParser/gen/gen-core/src/main/resources/com/github/xpenatan/jparser/generator/NativeTypes.hpp) · [Transfer scenarios](../examples/TestLib/app/core/src/main/java/demo/game/scenarios/TransferCalls.java)

The Java Builder and Gradle plugin supply the following interfaces. [SDK WebIDL](../jParser/gen/gen-idl/src/main/resources/com/github/xpenatan/jparser/model/NativeTypes.idl)

| WebIDL interface | Java representation |
|---|---|
| `NativeText`, `NativeBytes`, `NativeWide` | `String`, `ByteBuffer`, `long` (unsigned 64-bit bit pattern), respectively |
| `NativeBools`, `NativeOctets`, `NativeShorts`, `NativeInts`, `NativeLongs`, `NativeFloats`, `NativeDoubles` | `boolean[]`, `byte[]`, `short[]`, `int[]`, `long[]`, `float[]`, `double[]`, respectively |
| `NativeObjects` | An array of the library's configured object type. TestLib uses `javaType("NativeObjects", "SampleValue[]")`, corresponding to `jparser::NativeObjects<SampleValue>` or `std::vector<SampleValue*>` in C++. |

Libraries that already declare a transfer interface keep their declaration and C++ type. For a locally declared `NativeObjects`, the reader can still infer the element from `at(index)`. For a library-specific interface name, configure its Java Builder with `builder.javaType("EngineText", "DOMString")`. The Gradle DSL accepts the same mapping. An explicit `JavaType` comment takes precedence over the Builder setting, and the Builder setting takes precedence over the default. [TestLib declarations](../examples/TestLib/lib/builder/src/main/cpp/TestLib.idl)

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

`NativeInts` exposes a C++ vector through its constructor, size, append and indexed read methods. jParser exposes it as `int[]` by default. A Java callback implements `int[] invoke(int[] values)`. A Binder JavaScript callback receives a borrowed native address, wraps it as `NativeInts`, and returns the address of a live result vector. TestLib copies that vector before the native call returns. Keep the result alive through the call and unregister a retained JS listener before destroying it. Java-only mapping hints belong in comments so Emscripten sees ordinary Binder declarations. Use distinct Binder names with `[BindTo]` when overloads have the same arity. A `JavaName` hint can keep those methods overloaded in Java. For a same-arity constructor such as `MethodTest.fromText`, expose a static C++ factory returning a freshly allocated object and mark it `/* @jparser OwnedFactory */`. Java keeps the corresponding `createMethodTest(String)` overload and the returned object owns its handle. [TestLib declarations](../examples/TestLib/lib/builder/src/main/cpp/TestLib.idl) · [Native callback interfaces](../examples/TestLib/lib/builder/src/main/cpp/source/TestLib/include/testlib/CallbackInterfaces.hpp)

A one-argument instance setter retains its callback until replacement, removal or close. Mark a parameter `/* @jparser Scoped */` when the native method uses it during that call. The generated adapter releases its registration on both success and failure. For example, `CallbackTest.evaluate` accepts two scoped callbacks and returns their computed result. During an upcall, the generated bridge keeps its typed C++ arguments in a frame for that invocation. Java reads the arguments and writes the result through generated ABI operations. A nested call gets a separate frame. Borrowed objects passed to Java expire when the callback returns. For an object-pointer array input, the native function receives a vector of borrowed pointers. For indexed access to objects owned by native storage, TestLib returns a borrowed element from `SampleValues.at`. Callback returns that transfer ownership of a native object and callbacks that accept another callback have no 2.0 ownership contract.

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
plugins {
    id("com.github.xpenatan.jParser")
}

jParser {
    mavenGroup.set("example.testlib")
    libName.set("testlib")
    facadeName.set("TestLib")
    idlFile.set(layout.projectDirectory.file("src/main/cpp/TestLib.idl"))
    cppSourcePath(file("src/main/cpp/source/TestLib"))
    packageName.set("demo.testlib")
    nativeHeader.set("testlib/TestLib.hpp")

    nativeBuild {
        common {
            addCppSource(file("src/main/cpp/source/extensions"))
            cppInclude("src/**", "validation/**/*.cpp", "validation/**/*.cc")
            cppExclude("**/benchmarks/**")
            define("TESTLIB_ENABLE_VALIDATION", "1")
        }
        platform("web") {
            cppFlags("-Wall")
        }
        variant(NativeVariant.WEB) {
            linkerFlags("-sASSERTIONS=1")
        }
    }
}
```

The Builder writes compile-only declarations such as `MethodTest.java` and `TestLib.java` to `lib/core/src/main/java/demo/testlib/`. The game core uses `compileOnlyApi` so downstream modules can compile against those signatures and resolve recipes. Gradle resolves the core module from the project layout. The standalone Builder defaults to `../core/src/main/java` relative to the builder directory and accepts an explicit `coreSource(File)`.

Each JNI, FFM and TeaVM web module supplies concrete classes under the same public names. Their methods call static bindings in `demo.testlib.natives.TestLibNatives`. The C++ binding module generates jNative imports under the same names. Enable `obfuscateBindings(true)` on the Java Builder or in the Gradle extension for deterministic opaque holder and operation names. The public Java API and explicitly bound external symbols keep their names. The standalone SDK defaults to `bindings/<backend>/src/main/java` and accepts `adapterSource(LibraryBackend, File)` for a custom source root. The native browser launchers use the Emscripten files directly. The generator marks the Java files it owns, removes obsolete generated classes and preserves handwritten classes in the same package. Running `clean` on a module removes Java files marked as generated for that library. Cleaning the builder covers its core and all four binding source roots. The next build regenerates them.

The C facade, JNI and FFM C++ glue, web loader, recipe and discovery marker are build products under `lib/builder/build/generated/jparser/`. jParser also writes its CMake project under the build directory.

**Selecting native sources.** Set the primary directory with Java’s `cppSource(File)` or Gradle’s `cppSourcePath(...)`. Its `include/` directory supplies the public headers. Call `addCppSource(...)` once for each additional source directory. The Builder recursively discovers `.c`, `.C`, `.cc`, `.cpp`, `.cxx` and `.c++` files. With no include filters it selects all discovered files. A header-only library can supply just `include/`.

Each glob is case-sensitive and matches a path relative to **each source root**. Use `/` between directories. A literal path selects one file, `*` matches within one segment, `?` matches one character within a segment, and `**/` matches zero or more directories. Repeated `cppInclude(...)` calls accumulate alternatives. A `cppExclude(...)` match always removes the file, including when source roots overlap. The Builder compiles each selected file once per target and detects new and removed sources on subsequent builds.

In TestLib the first root contributes `src/MethodTest.cpp` and the second contributes `validation/Positive.cpp`, which implements `MethodTest.requirePositive()`. A new `validation/nested/check.cc` is picked up automatically. A file under `validation/benchmarks/` is skipped, even if its extension matches. [TestLib Java Builder](../examples/TestLib/lib/builder/src/main/java/demo/testlib/build/BuildLib.java) · [SDK build template](../jParser/gen/gen-build/src/main/resources/com/github/xpenatan/jparser/native-project.cmake)

When only the primary directory is configured and it contains a `CMakeLists.txt`, jParser delegates to that project. Its target defaults to `<library>_impl`, such as `testlib_impl`. Set `cmakeTarget` to use a different target name. Configuring an additional source root or an include or exclude pattern selects jParser’s generated target and source rules. A configured prebuilt variant uses its supplied binary and headers and skips source discovery.

### Native build settings

Each build collects settings from matching `nativeBuild` blocks in declaration order. Put shared defaults first. Compiler and linker arguments accumulate, and the last matching definition of a macro wins. Each block accepts `define`, `cFlags`, `cppFlags`, `linkerFlags`, `addCppSource`, `cppInclude` and `cppExclude`. Pass one toolchain argument per string. A static archive has no link step of its own. A web-static SDK carries its selected linker flags into the final game link.

| Block inside `nativeBuild` | Applies to |
|---|---|
| `common { ... }` | Every native build |
| `platform("linux") { ... }` | All desktop Linux builds. Other families are `windows` and `macos`. An exact ID such as `macos-aarch64` selects one architecture. |
| `platform("web") { ... }` | All Emscripten builds, including a web build run on a Windows, Linux or macOS host |
| `variant(NativeVariant.WEB) { ... }` | The Wasm runtime. Use `WEB_JS` for native JavaScript and `WEB_STATIC` for the Emscripten archive. Desktop variants are `STATIC`, `SHARED`, `STATIC_DEBUG` and `SHARED_DEBUG`. |
| `platform("windows", NativeVariant.SHARED_DEBUG) { ... }` | Only the Windows shared debug build |

The desktop tasks build for the current host. A platform block selects configuration when that target is built. For example, `platform("linux") { cppFlags("-Wextra") }` applies to a Linux native build. The Java Builder exposes the same selectors through `nativeBuild(builds -> { ... })`. Existing top-level flag calls keep their behavior, including the original `cppFlags(NativeVariant.WEB, ...)` overload applying to all web variants.

**Generate CMake without compiling.** Call `testlib.generateCMake(NativeVariant.STATIC)` from Java or run the named Gradle task below. Gradle writes `examples/TestLib/lib/builder/build/cmake/static/CMakeLists.txt` and `CMakePresets.json`. Java writes `cmake/<variant>/` under the Builder's configured output directory. The project references native sources and generated bindings in the current checkout. Regenerate it after moving the checkout or changing the Builder settings.

```powershell
.\gradlew.bat :examples:TestLib:lib:builder:generateCMakeStatic
```

The other task suffixes are `StaticDebug`, `Shared`, `SharedDebug`, `Web`, `WebJs` and `WebStatic`. The Java generation step writes files without invoking CMake or a native compiler. For a dependent library, pass its prerequisite SDK archives to `generateCMake(variant, archives)`. For `WEB_JS`, supply the prerequisites’ `<library>-native-web-static` archives. Gradle resolves those inputs for you. When a prerequisite comes from a local source project, Gradle can build that prerequisite to obtain its archive. To compile the exported library later, open the returned directory in a CMake IDE or run the two commands below from that directory with CMake 3.21 or later. Use an activated Emscripten shell for the web preset.

```shell
cmake --preset library
cmake --build --preset library
```

To have jParser build and package the native SDK, use `testlib.buildNative(NativeVariant.STATIC)` or `:examples:TestLib:lib:builder:buildNativeStatic`. Both use the generated CMake configuration and assemble the SDK under `jParser/<variant>/` in the Builder output directory.

The game code is the same across all four targets.

```java
try (MethodTest value = api.createMethodTest(40)) {
    value.add(2);
    return value.value();
}
```

The desktop launchers call `TestLibApp.run()`, which loads `testlib` and verifies the bindings on the calling thread. Both web launchers call `await jp_testlib()` and check that the native multiplication of 6 by 7 returns 42. [TestLib application](../examples/TestLib/app/core/src/main/java/demo/game/TestLibApp.java) · [FFM launcher](../examples/TestLib/app/platform/desktop/ffm/src/main/java/demo/game/FfmMain.java)

Java applications use `com.github.xpenatan.jparser.loader.JParserLibraryLoader`. Native `load(name)` completes after the named binding is ready or throws the load error. Native `loadAsync(name, ready, failed)` invokes one callback on a worker thread. The game constructs its facade after loading. Android JNI opens the packaged shared library by name. iOS JNI checks the symbols linked into the application. The optional TeaVM Java adapter uses `loadAsync`, which completes on the browser event loop. Calling `load(name)` on web throws `UnsupportedOperationException`. Mobile packaging is deferred. [Android JNI library loading](https://developer.android.com/ndk/guides/jni-tips#native-libraries) · [RoboVM iOS platform identifiers](https://github.com/MobiVM/robovm/blob/master/compiler/vm/rt/robovm/java_lang_System.c)

## Build and run commands

`:verifyExamples` runs the three examples on desktop JNI, FFM, jNative with static and shared linking, browser JavaScript and browser WebAssembly. For FFM failure checks the integration suite starts TestLib or SharedLib in a fresh JVM with a copy of its native SDK, then checks the exit status and diagnostic. Missing binaries and ABI mismatches reach the same game entry point that runs with a healthy SDK. JUnit covers the Java Builder SDK in `:jParser:gen:gen-build-tool:test`. [TestLib FFM launcher](../examples/TestLib/app/platform/desktop/ffm/src/main/java/demo/game/FfmMain.java) · [SharedLib FFM launcher](../examples/SharedLib/app/platform/desktop/ffm/src/main/java/demo/game/FfmMain.java)

The named task `:examples:TestLib:lib:builder:buildWithSdk` runs the Java `BuildLib` entry point. `:gradle-plugin:verifyStandaloneBuilder` stages the Maven SDK, builds and runs TestLib using plain Java entry points, and compares the generated library and game files with the plugin outputs.

Run each command from the checkout root. The builder generates TestLib’s bindings. The core and target modules package them. The builder’s `stageLibrary` task stages the Maven publications.

```powershell
.\gradlew.bat :examples:TestLib:lib:builder:generateBindings
.\gradlew.bat :examples:TestLib:lib:core:jar
.\gradlew.bat :examples:TestLib:lib:bindings:jni:jar
.\gradlew.bat :examples:TestLib:lib:bindings:jni:desktopJar
.\gradlew.bat :examples:TestLib:lib:bindings:ffm:desktopJar
.\gradlew.bat :examples:TestLib:lib:bindings:web:wasmJar
.\gradlew.bat :examples:TestLib:lib:bindings:web:jsJar
.\gradlew.bat :examples:TestLib:lib:builder:stageLibrary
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

To stage all four SharedLib libraries, run `./gradlew -p examples/SharedLib stageLibrary`. To stage just the core and label libraries, run `./gradlew :examples:SharedLib:libA:builder:stageLibrary :examples:SharedLib:libD:builder:stageLibrary`.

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
| `[-C;-NATIVE]` | The C compiler builds the authored body directly in the exported function in `abi/src/<library>_bindings.c`. The caller uses the C result directly. For a WebIDL `Status`-annotated method, Java throws `IllegalStateException` when the returned status is nonzero. |
| `[-CPP;-NATIVE]` | The body goes into the exported function in `abi/src/<library>.cpp`, with the configured upstream header in scope. The function uses C linkage and the facade handles C++ exceptions. |
| `[-JS;-NATIVE]` | The web generator puts the body into a TeaVM `@JSBody`. `[MODULE]` refers to the loaded Emscripten module. This override is available to Java consumers of the generated adapter. |

Choose one C or C++ body per operation. JNI calls its exported symbol, FFM binds that symbol, and jNative imports it from the static or shared SDK. Emscripten compiles the same implementation to Wasm or JavaScript. The default web adapter calls the corresponding native export. An optional JS block overrides that call for the browser. A method with only a JS block can use an ordinary Java method body as its shared fallback on the other backends. TeaVM C remains deferred.

Bodies use the generated ABI signature. Instance methods receive `self` as a handle. C code can call functions declared in the generated ABI header, including functions mapped with `bindSymbol`. C++ code can also use the upstream C++ types. When a base method has a Java body, a matching native implementation takes precedence over that Java fallback. Existing backend-specific Java editing commands still select the adapter whose Java source they edit.

The error convention comes from the binding declaration. Generated C++ wrappers catch exceptions, record failures in a thread-local slot, and the Java facade reads that slot after the call. Authored C bodies use their own return convention. A C body calling a fallible C++ wrapper must consume and translate its error explicitly, for example by returning a nonzero status from a `Status`-annotated binding.

The base Java reader identifies overloads by their full method signature. `-NATIVE` supplies the native body, `-REPLACE_BLOCK` replaces a Java method body, and `-REPLACE` supplies a target-local declaration. `-ADD` and `-ADD_RAW` add helpers. `-REMOVE` applies to a private helper. The builder can use `bindSymbol` for an existing exported C function. An unattached directive, conflicting replacement or removal of a public operation is diagnosed at its source. [Manual base methods](../examples/ManualLib/lib/base/src/main/java/demo/manual/ManualMath.java) · [Manual symbol bindings](../examples/ManualLib/lib/builder/build.gradle.kts)

Generated headings describe the code at that call site. JNI shows its C++ bridge, FFM shows Java lookup and invocation code under `[-JAVA;-DOWNCALL]`, and web shows the actual JavaScript. jNative shows a C declaration for a direct import or C++ when an adapter is needed. The shared implementation lives in the library’s generated ABI sources and in the `abi/` directory of each adapter’s sources JAR. Schema 5 recipes record typed callbacks, enum constants, native reference semantics and the hook names used to disambiguate overloads. They retain the C and C++ includes introduced in schema 4 and the C error convention introduced in schema 3. The SDK can also read schemas 1 through 4. `:gradle-plugin:verifyBindingHeadings` reads the written files and compares them with the emitted bridge, SDK declaration or script. Its game check also exercises mismatched arguments and symbols. [Binding verifier](../jParser/gen/gen-core/src/main/java/com/github/xpenatan/jparser/generator/BindingVerifier.java)

## How each target calls native code

### JNI

The library builder compiles the generated Java native declarations and a C++ JNI bridge. The JVM launcher compiles against `testlib-jni`. The default runtime JAR supplies one host binary containing the JNI bridge and C ABI. Calling `add` crosses the JNI entry point, which passes the handle and delta to `jp_testlib_v1_methodtest_add`. The portable wrapper converts a failing status into a Java exception. [JNI generator](../jParser/gen/gen-jni/src/main/java/com/github/xpenatan/jparser/jni/JniGenerator.java)

#### ManualLib JNI modules

ManualLib generates its reusable JNI implementation in `examples/ManualLib/lib/bindings/jni`. The builder reads the binding headings in `ManualMath.java` and writes the concrete API and `natives/ManualNatives.java` under `bindings/jni/src/main/java/demo/manual/`. That module compiles the class into `manual-jni-0.1.0.jar`. [Library builder](../examples/ManualLib/lib/builder/build.gradle.kts) · [Handwritten bindings](../examples/ManualLib/lib/base/src/main/java/demo/manual/ManualMath.java) · [JNI binding module](../examples/ManualLib/lib/bindings/jni/build.gradle.kts)

The ManualLib launcher uses the `manual-jni` binding JAR. Its default runtime adds the host classifier with `manual.dll` on Windows. Combined mode supplies the native methods from the game binary. [JNI launcher](../examples/ManualLib/app/platform/desktop/jni/build.gradle.kts)

```powershell
.\gradlew.bat :examples:ManualLib:lib:bindings:jni:jar
.\gradlew.bat :examples:ManualLib:app:platform:desktop:jni:run
```

### FFM

The library builds the FFM adapter for Java 22 or later. It loads the shared library and looks up its exported C symbols. For TestLib’s `add`, the adapter caches a downcall handle with `FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_INT)`. The launcher enables native access. Calls go through the C ABI directly. [FFM generator](../jParser/gen/gen-ffm/src/main/java/com/github/xpenatan/jparser/ffm/FfmGenerator.java)

### Browser JavaScript and WebAssembly

In `web/js`, Emscripten emits `testlib.js` with `-sWASM=0`. In `web/wasm`, Emscripten emits `testlib.wasm` and the JavaScript glue that loads it. The two launchers take the same `index.html` and `main.js` from `app/core/src/main/resources`. The page waits for module initialization, checks the native multiply export and prints `pass` or `fail` in the console. [TestLib browser entry point](../examples/TestLib/app/core/src/main/resources/main.js)

### jNative

1. The library builder publishes the portable Java API (`core` by default). It embeds a marker with the library identity and metadata coordinates. It also produces the `testlib-recipe` JAR and native SDKs for the chosen platform and linkage.
2. The jParser consumer plugin follows the launcher's dependencies, checks the API and ABI and attaches the generated Java files to the `cpp` source set. In a dedicated C++ launcher use `jParser { sourceSet.set("main") }` to attach them to `main`.
3. The app chooses its entry point and compiler version, passes the generated inputs to jNative and packages the result. CMake links its executable against the selected static or shared libraries.

| jParser consumer task | Output | Used by the app |
| --- | --- | --- |
| `generateJNativeBindings` | `build/generated/jparser/jnative/` | Compile `java/`, pass the headers in `native/` to `nativeFile` and each line of `exports.txt` to `exportClass`. The list is empty for libraries without callbacks. |
| `prepareJNativeStaticSdk` | `build/jparser/static/` | Use `generator.txt` and `jparser.cmake` to link the SDK archives. |
| `prepareJNativeSharedSdk` | `build/jparser/shared/` | Use the same generator and CMake inputs, and distribute the contents of `runtime/` beside the executable. |

The SDK tasks depend on binding generation. They also support `StaticDebug` and `SharedDebug`. For mixed links, include the prepared `runtime/` directory's contents even when the default is static.

**Migrating an app.** Move the entry point from `jParser.mainClass` to `NativeBuilder.mainClass(...)`, select the jNative version in the app's dependencies and put CMake options and output paths on its `NativeBuilder`. The app now defines any `buildJNative*` and `runJNative*` tasks it needs. A Java caller that used the former `JNativeBuild` helper can pass the two directories returned by `GameBuilder` to its own builder as shown [above](#builder-sdk).

The recipe is serialized **build output**. It records the operation’s Java signature, C symbol, ownership rules, selected binding bodies and source locations. A library’s normal source tree contains the builder, IDL or base Java and its native sources or binaries. Framework and game authors can inspect the generated recipe for diagnostics. [Game generation task](../gradle-plugin/src/main/kotlin/com/github/xpenatan/jparser/gradle/GenerateGameBindings.kt) · [jNative generator](../jParser/gen/gen-jnative/src/main/java/com/github/xpenatan/jparser/jnative/JNativeGenerator.java)

## Source builds and prebuilt libraries

For a **published library**, the game resolves the API, generated recipe and SDKs from Maven. For TestLib on Windows x64 the release variants include `testlib-native-windows-x86_64-static` and `testlib-native-windows-x86_64-shared`. Debug variants have a `-debug` suffix. A static archive is a link input. A Windows shared SDK carries the import library used by the linker and the DLL used at runtime.

In this checkout the example dependency substitutions select the library’s core, adapter, recipe and native SDK as Gradle project outputs. The jParser consumer plugin reads coordinates from the selected API projects before their JARs exist, then verifies the generated metadata when its tasks run. [Example project dependencies](../gradle-plugin/build.gradle.kts)

For a **library in a separate source checkout**, the game includes that external build and substitutes the Maven API dependency with its `:core` project. `jParser.fromSource("testlib","testlibSource")` requests the recipe and SDK from that included build’s `:builder` tasks. An optional third argument identifies a nested builder, such as `:libB:builder` for the SharedLib writer. Editing `MethodTest.cpp` rebuilds the native binary. Changing only a C or C++ body rebuilds the native SDK. The game adapter can stay byte-identical while its imported signature stays the same. [External consumption tests](../buildSrc/src/main/kotlin/com/github/xpenatan/jparser/verification/ConsumerChecks.kt)

```powershell
.\gradlew.bat :gradle-plugin:verifyJNativeStaticFromSource
.\gradlew.bat :gradle-plugin:verifyJNativeSharedFromSource
```

For an **upstream binary**, the library builder calls `prebuilt(platform, variant, binary, headers, importLibrary)`. The import library is optional on platforms where the linker uses the shared binary itself. The package still needs declarations for the calls it exposes. The [TestLib builder](../examples/TestLib/lib/builder/build.gradle.kts) accepts `-PtestlibEngine=<SDK directory>` for both variants. Run `:gradle-plugin:verifyPrebuiltInputs` to build the [upstream library](../examples/TestLib/lib/builder/src/main/cpp/engine/CMakeLists.txt) and exercise its static and shared packages.

## Native libraries that depend on other libraries

The game and its libraries sit side by side, as in 1.x. Each library has its own `base`, `builder`, `core` and named target projects.

```text
examples/SharedLib/
  app/      game core and platform launchers
  libA/     corelib, owns native State
  libB/     writer, links to libA
  libC/     reader, links to libA
  libD/     label, an independent native library
```

In both versions, B includes A’s header and operates on A’s state. The 2.0 writer declares its native prerequisite and the imported Java type in its builder. [1.x SharedLib](https://github.com/xpenatan/jParser/tree/f8553dab60409885ec082231abb75c95a56284f9/examples/SharedLib) · [Writer builder](../examples/SharedLib/libB/builder/build.gradle.kts)

```kotlin
nativeDependency("corelib", "example.shared:corelib-core:0.1.0", "1")
importType("corelib", "State", "demo.shared.corelib.State")
webHost.set("corelib")
```

The native build links the extension to the core SDK. Shared builds load the core first. Static builds resolve both archives into the executable. The Wasm core sets `webMain`, and extensions use its Emscripten memory and function table. The JavaScript launcher checks each library independently. The check inspects the extension archives, DLL imports and the final link map, and opens an extension with a deliberately incompatible core. [Core builder](../examples/SharedLib/libA/builder/build.gradle.kts) · [Shared game](../examples/SharedLib/app/core/src/main/java/demo/game/Game.java)

The same Java adapters can load per-library binaries or one combined binary. The game selects the form through the Java Builder or consumer plugin. [Java bindings and native distribution](native-packaging.md)

## Ownership and compatibility

The public API tracks owned and borrowed native handles. Closing an owner invalidates its borrowed views. jParser transfers UTF-8 with an explicit byte count. A native C-string signature reads through the first zero byte. A writable buffer uses its current position and remaining bytes. TestLib declares `/* @jparser MinBytes=3 */` on `Transfers.fill`. Its game checks that the binding rejects read-only and undersized buffers. [TestLib WebIDL](../examples/TestLib/lib/builder/src/main/cpp/TestLib.idl) · [Buffer scenarios](../examples/TestLib/app/core/src/main/java/demo/game/scenarios/TransferCalls.java)

A retained listener stays reachable until replacement, unregistration and completion of outstanding native calls. JNI uses a global reference, FFM a shared upcall arena, web a function-table entry, and jNative a retained handle. TestLib attaches listeners to two independent native objects and checks that closing one leaves the other listener active. Desktop builds invoke the listener on a native worker thread and join it before returning. The single-threaded browser build invokes it on the calling thread. [Callback scenarios](../examples/TestLib/app/core/src/main/java/demo/game/scenarios/CallbackCalls.java)

The recipe schema, Java API signature and native ABI fingerprint cover different compatibility boundaries. The SDK also identifies its host platform, linkage, build configuration, compiler and runtime. The game checks these before using the selected SDK. Tool snapshots retain the `<commit-hash>-SNAPSHOT` version. `:verifyJParser2` exercises the examples, prebuilt and source builds, static and shared C++ executables, and isolated Maven consumers. TeaVM C is deferred. [Build and qualification tasks](../README.md#build)

## External library use cases

These are candidate integrations after the 2.0 API stabilizes. Checkout paths below are relative to `E:\Dev\Projects\java\`. The executable examples in this repository qualify the mechanisms used by these cases.

| Checkout | Candidate integration |
|---|---|
| `jImGui` | Publish one ImGui core. Load an extension against that core and pass the same native context between them. SharedLib demonstrates this arrangement. |
| `jJolt` | Package a native Jolt build and its headers. A JVM physics tool opens its published binding and a jNative game links the matching native SDK. |
| `jLua` | Keep the Lua VM and its public Java API in the library. A game that registers a Java callback needs the callback bridge for its launcher. |
| `jBox2D` | Keep the library’s Java core coordinates and let the game select its Box2D binary. |
| `jBox3D` | Bind the physics library in its own builder. A desktop game can use the Java API with the JVM adapter or a statically linked native executable. |
| `jWebGPU` | Keep browser-specific JavaScript in the web binding. A desktop game needs the recipe and a compatible native WebGPU implementation and headers. |
