package com.github.xpenatan.jparser.gradle

import com.github.xpenatan.jparser.builder.LibraryBindings
import com.github.xpenatan.jparser.builder.ModuleJavaSources
import com.github.xpenatan.jparser.builder.tool.LibraryBackend
import org.gradle.api.provider.MapProperty
import java.io.File
import com.github.xpenatan.jparser.builder.LibraryPublication
import com.github.xpenatan.jparser.model.LibraryDefinition
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.*

@org.gradle.work.DisableCachingByDefault(because = "Module source sets contain both handwritten and generated Java")
abstract class GenerateBindings : DefaultTask() {
    @get:Input abstract val definition: Property<LibraryDefinition>
    @get:Internal abstract val builderDirectory: DirectoryProperty
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val sources: ConfigurableFileCollection
    @get:Input abstract val publication: Property<LibraryPublication>
    @get:OutputDirectory abstract val destination: DirectoryProperty
    @get:Internal abstract val coreSources: DirectoryProperty
    @get:Internal abstract val adapterSources: MapProperty<LibraryBackend, File>

    init {
        outputs.upToDateWhen {
            val library = definition.get().library()
            val generated = destination.get().asFile
            ModuleJavaSources.current(library, coreSources.get().asFile, generated, "core") &&
                adapterSources.get().all { (backend, source) -> ModuleJavaSources.current(library, source, generated, backend.directory) }
        }
    }

    @TaskAction
    fun generate() {
        LibraryBindings.generate(builderDirectory.get().asFile, definition.get(), publication.get(), destination.get().asFile,
            coreSources.get().asFile, adapterSources.get())
    }
}
