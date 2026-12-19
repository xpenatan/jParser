package com.github.xpenatan.jparser.gradle

import com.github.xpenatan.jparser.model.LibraryDefinition
import com.github.xpenatan.jparser.builder.Builder
import com.github.xpenatan.jparser.builder.NativeBuilds
import com.github.xpenatan.jparser.builder.NativeBuildOptions
import com.github.xpenatan.jparser.builder.tool.LibraryBackend
import com.github.xpenatan.jparser.builder.NativeVariant
import org.gradle.api.GradleException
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

    init {
        libName.convention(builder.parent?.name ?: builder.name)
        facadeName.convention(libName.map { Builder.defaultFacade(it) })
        mavenGroup.convention(builder.providers.provider { builder.group.toString().ifBlank { packageName.get() } })
        apiArtifact.convention(Builder.DEFAULT_API_ARTIFACT)
        moduleCoreSuffix.convention("core")
        platformModulePath.convention(LibraryBackend.DEFAULT_PLATFORM_MODULE)
        bindingsModulePath.convention(LibraryBackend.DEFAULT_BINDINGS_MODULE)
        moduleJNISuffix.convention(bindingModule(LibraryBackend.JNI, platformModule(LibraryBackend.JNI.platformPath, "jni")))
        moduleFFMSuffix.convention(bindingModule(LibraryBackend.FFM, platformModule(LibraryBackend.FFM.platformPath, "desktop-ffm")))
        emscriptenDirectory.convention(builder.layout.dir(builder.provider {
            adapterModule(LibraryBackend.WEB).layout.buildDirectory.dir("emscripten").get().asFile
        }))
        moduleWebSuffix.convention(bindingModule(LibraryBackend.WEB, platformModule(LibraryBackend.WEB.platformPath, "teavm")))
        moduleCppSuffix.convention(bindingsModulePath.map { "$it/cpp" })
        abiMajor.convention(Builder.DEFAULT_ABI_MAJOR)
        cppSourceDir.convention(builder.layout.projectDirectory.dir(Builder.DEFAULT_CPP_PATH))
        baseSourceDir.convention(findLibraryModule("base")?.layout?.projectDirectory?.dir("src/main/java")
            ?: builder.layout.projectDirectory.dir(Builder.DEFAULT_BASE_PATH))
        cmakeTarget.convention(libName.map { Builder.defaultTarget(it) })
        webMain.convention(false)
        webHost.convention("")
        features.convention(emptyMap())
    }

    private fun bindingModule(backend: LibraryBackend, legacy: Provider<String>): Provider<String> =
        bindingsModulePath.map { parent ->
            val preferred = "$parent/${backend.moduleName}"
            when {
                findLibraryModule(preferred) != null -> preferred
                backend == LibraryBackend.WEB && findLibraryModule("$parent/teavm") != null -> "$parent/teavm"
                findLibraryModule(parent) == null && findLibraryModule(legacy.get()) != null -> legacy.get()
                else -> preferred
            }
        }

    private fun platformModule(backendPath: String, legacySuffix: String): Provider<String> =
        builder.providers.provider {
            val family = backendPath.substringBefore('/')
            val leaf = backendPath.substringAfter('/')
            val root = platformModulePath.get().replace(':', '/').trimEnd('/')
            val parent = if (root.isEmpty()) family else "$root/$family"
            val parents = if (root == LibraryBackend.DEFAULT_PLATFORM_MODULE) listOf(parent, family) else listOf(parent)
            val names = listOfNotNull(leaf, moduleName.orNull?.let { "$it-$legacySuffix" })
            for (candidate in parents) {
                val registered = findLibraryModule(candidate)?.childProjects.orEmpty()
                val name = names.firstOrNull { it in registered }
                if (name != null) return@provider "$candidate/$name"
            }
            "$parent/$leaf"
        }

    fun shared(configure: JParserExtension.() -> Unit) {
        configureLibrary.add { shared {} }
        configure()
    }

    fun jni(configure: JniScope.() -> Unit) {
        configureLibrary.add { jni { JniScope(it).configure() } }
    }

    fun jni(name: String, configure: JniScope.() -> Unit) {
        configureLibrary.add { jni(name) { JniScope(it).configure() } }
    }

    fun ffm(configure: DesktopScope<NativeBuildOptions>.() -> Unit) {
        configureLibrary.add { ffm { DesktopScope(it).configure() } }
    }

    fun ffm(name: String, configure: DesktopScope<NativeBuildOptions>.() -> Unit) {
        configureLibrary.add { ffm(name) { DesktopScope(it).configure() } }
    }

    fun cpp(configure: CppScope.() -> Unit) {
        configureLibrary.add { cpp { CppScope(it).configure() } }
    }

    fun cpp(name: String, configure: CppScope.() -> Unit) {
        configureLibrary.add { cpp(name) { CppScope(it).configure() } }
    }

    /** Generate the Java browser binding and its Wasm library. */
    fun web(configure: @JParserDsl NativeBuildOptions.() -> Unit = {}) {
        configureLibrary.add { web(configure) }
    }

    fun web(name: String, configure: @JParserDsl NativeBuildOptions.() -> Unit = {}) {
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

    fun define(name: String, value: String) { configureLibrary.add { define(name, value) } }
    fun define(variant: NativeVariant, name: String, value: String) { configureLibrary.add { define(variant, name, value) } }

    fun cFlags(vararg values: String) { configureLibrary.add { cFlags(*values) } }
    fun cFlags(variant: NativeVariant, vararg values: String) { configureLibrary.add { cFlags(variant, *values) } }

    fun cmake(vararg arguments: String) { configureLibrary.add { cmake(*arguments) } }
    fun debugSymbols(enabled: Boolean) { configureLibrary.add { debugSymbols(enabled) } }
    fun customDebugSymbols() { configureLibrary.add { customDebugSymbols() } }
    fun cppStandard(standard: Int) { configureLibrary.add { cppStandard(standard) } }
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

    @JvmOverloads
    fun nativeDependency(library: String, api: String, abi: String, linkage: String = "any") {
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

    fun adapterModule(backend: LibraryBackend): Project = libraryModule(when (backend) {
        LibraryBackend.JNI -> moduleJNISuffix.get()
        LibraryBackend.FFM -> moduleFFMSuffix.get()
        LibraryBackend.WEB -> moduleWebSuffix.get()
        LibraryBackend.CPP -> moduleCppSuffix.get()
    })

    fun sdk(): Builder {
        if (!packageName.isPresent || !nativeHeader.isPresent) {
            throw GradleException("${builder.path} jParser requires packageName and nativeHeader")
        }
        val sdk = Builder.library(builder.projectDir, libName.get(), packageName.get(), nativeHeader.get())
            .publication(mavenGroup.get(), apiArtifact.get(), builder.version.toString())
            .buildDirectory(builder.layout.buildDirectory.get().asFile)
            .emscriptenDirectory(emscriptenDirectory.get().asFile)
            .facadeName(facadeName.get()).abiMajor(abiMajor.get()).cmakeTarget(cmakeTarget.get())
            .cppSource(cppSourceDir.get().asFile).baseSource(baseSourceDir.get().asFile)
            .coreSource(libraryModule(moduleCoreSuffix.get()).file("src/main/java"))
            .webHost(webHost.get()).webMain(webMain.get()).features(features.get())
        idlFile.orNull?.asFile?.let(sdk::idlFile)
        nativeCHeader.orNull?.let(sdk::nativeCHeader)
        for (backend in LibraryBackend.values()) {
            val owner = adapterModule(backend)
            val sourceSet = if (owner == builder) backend.directory else "main"
            val sources = if (owner == builder && (backend == LibraryBackend.WEB || backend == LibraryBackend.CPP))
                builder.layout.buildDirectory.dir("generated/${backend.directory}/java").get().asFile else owner.file("src/$sourceSet/java")
            sdk.adapterSource(backend, sources)
        }
        configureLibrary.forEach { it(sdk) }
        return sdk
    }
}
