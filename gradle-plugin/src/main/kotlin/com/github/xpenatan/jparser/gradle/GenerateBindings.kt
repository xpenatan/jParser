package com.github.xpenatan.jparser.gradle

import com.github.xpenatan.jparser.builder.LibraryPlan
import com.github.xpenatan.jparser.builder.ModuleJavaSources
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.*

@org.gradle.work.DisableCachingByDefault(because = "Module source sets contain both handwritten and generated Java")
abstract class GenerateBindings : DefaultTask() {
    @get:Input abstract val request: Property<LibraryPlan.Bindings>
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val sources: ConfigurableFileCollection
    @get:OutputDirectory abstract val destination: DirectoryProperty

    init {
        outputs.upToDateWhen {
            val plan = request.get()
            val library = plan.definition().library()
            val generated = destination.get().asFile
            ModuleJavaSources.current(library, plan.core(), generated, "core") &&
                plan.sources().all { (backend, source) -> ModuleJavaSources.current(library, source, generated, backend.directory) }
        }
    }

    @TaskAction
    fun generate() {
        request.get().generate(destination.get().asFile)
    }
}
