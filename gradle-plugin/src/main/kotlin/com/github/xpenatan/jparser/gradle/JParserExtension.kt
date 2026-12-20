package com.github.xpenatan.jparser.gradle

import com.github.xpenatan.jparser.model.LibraryDefinition
import com.github.xpenatan.jparser.builder.Builder
import com.github.xpenatan.jparser.builder.FfmBindingOptions
import com.github.xpenatan.jparser.builder.NativeBuilds
import com.github.xpenatan.jparser.builder.NativeBuildOptions
import com.github.xpenatan.jparser.builder.LibraryTargets.WebOptions
import com.github.xpenatan.jparser.builder.tool.LibraryBackend
import com.github.xpenatan.jparser.builder.NativeVariant
import com.github.xpenatan.jparser.builder.LibraryLayout
import org.gradle.api.Project
import org.gradle.api.component.SoftwareComponentFactory
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import java.util.Properties
import javax.inject.Inject

private val toolVersions = Properties().apply {
    checkNotNull(JParserExtension::class.java.getResourceAsStream("/com/github/xpenatan/jparser/version.properties")).use(::load)
}
internal val defaultJNativeVersion: String = toolVersions.getProperty("jnative")

/** Settings shared by WebIDL and handwritten Java bindings. */
@JParserDsl
abstract class JParserExtension @Inject constructor(private val builder: Project) {
    abstract val libName: Property<String>
    abstract val packageName: Property<String>
    abstract val facadeName: Property<String>
    abstract val mavenGroup: Property<String>
    abstract val apiArtifact: Property<String>
    /** Native ABI version. The Builder defaults to 1. */
    abstract val abiMajor: Property<Int>
    /** Optional prefix for platform project names. */
    abstract val moduleName: Property<String>
    /** Parent project path for platform modules. */
    abstract val platformModulePath: Property<String>
    /** Gradle project path containing the per-backend binding modules. */
    abstract val bindingsModulePath: Property<String>
    abstract val emscriptenDirectory: DirectoryProperty
    @get:Inject internal abstract val componentFactory: SoftwareComponentFactory
    abstract val moduleCppSuffix: Property<String>
    abstract val moduleCoreSuffix: Property<String>
    abstract val moduleJNISuffix: Property<String>
    abstract val moduleFFMSuffix: Property<String>
    abstract val moduleWebSuffix: Property<String>
    abstract val nativeHeader: Property<String>
    abstract val nativeCHeader: Property<String>
    abstract val cmakeTarget: Property<String>
    abstract val cppSourceDir: DirectoryProperty
    abstract val baseSourceDir: DirectoryProperty
    abstract val idlFile: RegularFileProperty
    abstract val webMain: Property<Boolean>
    abstract val webHost: Property<String>
    abstract val features: MapProperty<String, String>
    val hostPlatform: String get() = Builder.hostPlatform()
    val toolVersion: String get() = toolVersions.getProperty("version")
    internal val teaVmVersion: String get() = toolVersions.getProperty("teavm")

    private val configureLibrary = mutableListOf<Builder.() -> Unit>()

    private fun Project.module() = LibraryLayout.Module(projectDir, layout.buildDirectory.get().asFile)

    internal fun modules() = LibraryLayout { path -> findLibraryModule(path)?.module() }.also { layout ->
        moduleCoreSuffix.orNull?.let(layout::core)
        platformModulePath.orNull?.let(layout::platform)
        bindingsModulePath.orNull?.let(layout::bindings)
        moduleName.orNull?.let(layout::prefix)
        moduleJNISuffix.orNull?.let { layout.adapter(LibraryBackend.JNI, it) }
        moduleFFMSuffix.orNull?.let { layout.adapter(LibraryBackend.FFM, it) }
        moduleWebSuffix.orNull?.let { layout.adapter(LibraryBackend.WEB, it) }
        moduleCppSuffix.orNull?.let { layout.adapter(LibraryBackend.CPP, it) }
    }

    /** Shared platform settings are inherited only by bindings that select that platform. */
    fun shared(configure: JParserExtension.() -> Unit) {
        val start = configureLibrary.size
        configure()
        val actions = configureLibrary.subList(start, configureLibrary.size).toList()
        configureLibrary.subList(start, configureLibrary.size).clear()
        configureLibrary.add { shared { sdk -> actions.forEach { it(sdk) } } }
    }

    /** Generation only. Defaults and listener resolution belong to the Java Builder. */
    fun ffm(configure: @JParserDsl FfmBindingOptions.() -> Unit) {
        configureLibrary.add { ffm(configure) }
    }

    fun generationDebugListener(enabled: Boolean) { configureLibrary.add { generationDebugListener(enabled) } }
    fun finalClass(value: Boolean) { configureLibrary.add { finalClass(value) } }
    fun finalClass(type: String, value: Boolean) { configureLibrary.add { finalClass(type, value) } }
    fun removeFinalClass(type: String) { configureLibrary.add { removeFinalClass(type) } }
    fun subPackage(type: String, path: String) { configureLibrary.add { subPackage(type, path) } }
    fun removeSubPackage(type: String) { configureLibrary.add { removeSubPackage(type) } }
    fun manualOwnership(type: String) { configureLibrary.add { manualOwnership(type) } }
    fun removeManualOwnership(type: String) { configureLibrary.add { removeManualOwnership(type) } }
    fun nativeHelpers(vararg types: String) { configureLibrary.add { nativeHelpers(*types) } }
    fun removeNativeHelper(type: String) { configureLibrary.add { removeNativeHelper(type) } }
    fun ownedString(key: String, parameter: String) { configureLibrary.add { ownedString(key, parameter) } }
    fun removeOwnedString(key: String, parameter: String) { configureLibrary.add { removeOwnedString(key, parameter) } }
    fun javaChar(key: String, parameter: String) { configureLibrary.add { javaChar(key, parameter) } }
    fun removeJavaChar(key: String, parameter: String) { configureLibrary.add { removeJavaChar(key, parameter) } }
    fun javaCharReturn(key: String) { configureLibrary.add { javaCharReturn(key) } }
    fun removeJavaCharReturn(key: String) { configureLibrary.add { removeJavaCharReturn(key) } }


    fun windows(configure: @JParserDsl NativeBuildOptions.() -> Unit) { configureLibrary.add { windows(configure) } }
    fun linux(configure: @JParserDsl NativeBuildOptions.() -> Unit) { configureLibrary.add { linux(configure) } }
    fun macos(configure: @JParserDsl NativeBuildOptions.() -> Unit) { configureLibrary.add { macos(configure) } }
    fun android(configure: @JParserDsl NativeBuildOptions.() -> Unit) { configureLibrary.add { android(configure) } }
    fun ios(configure: @JParserDsl NativeBuildOptions.() -> Unit) { configureLibrary.add { ios(configure) } }
    fun web(configure: @JParserDsl NativeBuildOptions.() -> Unit) { configureLibrary.add { web(configure) } }

    fun jni(name: String, configure: JniScope.() -> Unit) {
        configureLibrary.add { jni(name) { JniScope(it).configure() } }
    }

    fun ffm(name: String, configure: DesktopScope<NativeBuildOptions>.() -> Unit) {
        configureLibrary.add { ffm(name) { DesktopScope(it).configure() } }
    }

    fun cpp(name: String, configure: CppScope.() -> Unit) {
        configureLibrary.add { cpp(name) { CppScope(it).configure() } }
    }

    /** Generate the Java browser binding and its Wasm library. */
    fun web(name: String, configure: @JParserDsl WebOptions.() -> Unit = {}) {
        configureLibrary.add { web(name, configure) }
    }

    fun prebuiltSdk(directory: Provider<*>, engine: String) {
        configureLibrary.add { prebuiltSdk(directory.orNull?.let(builder::file), engine) }
    }

    fun cppSourcePath(directory: Any) = cppSourceDir.set(builder.file(directory))

    fun nativeBuild(configure: NativeBuildDsl.() -> Unit) {
        val settings = NativeBuilds()
        NativeBuildDsl(settings).configure()
        configureLibrary.add { nativeBuild(settings) }
    }

    fun addCppSource(directory: Any) {
        val source = builder.file(directory)
        configureLibrary.add { addCppSource(source) }
    }

    fun cppInclude(vararg patterns: String) {
        configureLibrary.add { cppInclude(*patterns) }
    }

    fun cppExclude(vararg patterns: String) {
        configureLibrary.add { cppExclude(*patterns) }
    }

    fun cFlags(vararg values: String) { configureLibrary.add { cFlags(*values) } }
    fun cFlags(variant: NativeVariant, vararg values: String) { configureLibrary.add { cFlags(variant, *values) } }

    /** Reset inherited -D and -G options, including the default C++ standard. */
    fun clearCmake() { configureLibrary.add { clearCmake() } }
    /** Replace the Builder header (CMake 3.20, C and C++). Call with no arguments to omit it. */
    fun cmakeLists(vararg lines: String) { configureLibrary.add { cmakeLists(*lines) } }
    /** Add or replace with -DKEY=value, remove with "-U", "KEY". The Builder defaults to C++17. */
    fun cmake(vararg arguments: String) { configureLibrary.add { cmake(*arguments) } }
    fun cppFlags(vararg values: String) { configureLibrary.add { cppFlags(*values) } }
    fun cppFlags(variant: NativeVariant, vararg values: String) { configureLibrary.add { cppFlags(variant, *values) } }

    fun linkerFlags(vararg values: String) { configureLibrary.add { linkerFlags(*values) } }
    fun linkerFlags(variant: NativeVariant, vararg values: String) { configureLibrary.add { linkerFlags(variant, *values) } }

    fun bindSymbol(method: String, symbol: String) {
        configureLibrary.add { bindSymbol(method, symbol) }
    }

    fun obfuscateBindings(enabled: Boolean) {
        configureLibrary.add { obfuscateBindings(enabled) }
    }

    fun javaType(interfaceName: String, transferType: String) {
        configureLibrary.add { javaType(interfaceName, transferType) }
    }

    fun nativeMethod(method: String, cppMethod: String) {
        configureLibrary.add { nativeMethod(method, cppMethod) }
    }

    fun importType(library: String, cppType: String, javaType: String) {
        configureLibrary.add { importType(library, cppType, javaType) }
    }

    fun nativeDependency(library: String, api: String, abi: String, linkage: String) {
        configureLibrary.add { nativeDependency(library, api, abi, linkage) }
    }

    @JvmOverloads
    fun prebuilt(platform: String, variant: String, binary: Any, headers: Any, importLibrary: Any? = null) {
        val selected = NativeVariant.forClassifier(variant)
        val file = builder.file(binary)
        val includes = builder.file(headers)
        val implib = importLibrary?.let(builder::file)
        configureLibrary.add { prebuilt(platform, selected, file, includes, implib) }
    }

    fun binaryFor(platform: String, variant: String) = sdk().binaryFor(platform, NativeVariant.forClassifier(variant))
    fun definition(): LibraryDefinition = sdk().definition()

    fun findLibraryModule(path: String): Project? = (builder.parent ?: builder).findProject(path.replace('/', ':'))

    fun libraryModule(path: String): Project = findLibraryModule(path) ?: builder

    fun coreModule(): Project = libraryModule(modules().core())

    fun adapterModule(backend: LibraryBackend): Project = libraryModule(modules().adapter(backend))

    fun sdk(): Builder {
        val sdk = Builder.project(builder.projectDir, builder.parent?.name, builder.name,
            libName.orNull, packageName.orNull, nativeHeader.orNull)
            .projectPublication(builder.group.toString(), mavenGroup.orNull, apiArtifact.orNull, builder.version.toString())
        modules().applyTo(sdk, builder.module())
        emscriptenDirectory.orNull?.asFile?.let(sdk::emscriptenDirectory)
        facadeName.orNull?.let(sdk::facadeName)
        cmakeTarget.orNull?.let(sdk::cmakeTarget)
        cppSourceDir.orNull?.asFile?.let(sdk::cppSource)
        baseSourceDir.orNull?.asFile?.let(sdk::baseSource)
        webHost.orNull?.let(sdk::webHost)
        webMain.orNull?.let(sdk::webMain)
        features.orNull?.let(sdk::features)
        abiMajor.orNull?.let(sdk::abiMajor)
        idlFile.orNull?.asFile?.let(sdk::idlFile)
        nativeCHeader.orNull?.let(sdk::nativeCHeader)
        configureLibrary.forEach { it(sdk) }
        return sdk
    }
}
