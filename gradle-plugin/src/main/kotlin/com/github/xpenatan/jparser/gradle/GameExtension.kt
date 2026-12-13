package com.github.xpenatan.jparser.gradle

import com.github.xpenatan.jparser.builder.Builder
import com.github.xpenatan.jparser.builder.tool.LibraryBackend
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import java.io.File

abstract class GameExtension {
    abstract val combinedBackend: Property<LibraryBackend>
    /** Desktop OS/architecture or Emscripten target requested from binding dependencies. */
    abstract val nativeTarget: Property<String>
    abstract val combinedOutputName: Property<String>
    abstract val useCombinedRuntime: Property<Boolean>
    abstract val sourceSet: Property<String>
    abstract val mainClass: Property<String>
    abstract val jNativeVersion: Property<String>
    abstract val cmakeArguments: ListProperty<String>
    abstract val nativeBuildDirectory: DirectoryProperty
    abstract val sourceBuilds: MapProperty<String, String>
    abstract val sourceProjects: MapProperty<String, String>
    abstract val libraryLinkage: MapProperty<String, String>
    abstract val requiredFeatures: MapProperty<String, String>
    val hostPlatform: String get() = Builder.hostPlatform()

    internal var webSources: File? = null
        private set

    /** Serve the handwritten page and the Emscripten libraries declared as runtime dependencies. */
    @JvmOverloads
    fun webApplication(sources: File = File("src/main/resources")) {
        nativeTarget.convention("wasm")
        webSources = sources
    }

    /** Request the recipe and SDK from a library's builder in an included Gradle build. */
    @JvmOverloads
    fun fromSource(library: String, includedBuild: String, projectPath: String = ":builder") {
        require(library.matches(Regex("[A-Za-z_][A-Za-z0-9_]*"))) { "Invalid library name $library" }
        require(projectPath == ":" || projectPath.matches(Regex("(:[A-Za-z0-9_.-]+)+"))) {
            "Invalid included Gradle project path $projectPath"
        }
        sourceBuilds.put(library, includedBuild)
        sourceProjects.put(library, projectPath)
    }
}
