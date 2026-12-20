package com.github.xpenatan.jparser.gradle

import com.github.xpenatan.jparser.builder.LibraryPlan
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.MapProperty
import com.github.xpenatan.jparser.builder.tool.LibraryBackend
import org.gradle.api.tasks.*

@org.gradle.work.DisableCachingByDefault(because = "Module source sets contain both handwritten and generated Java")
abstract class GenerateBindings : DefaultTask() {
    @get:Input abstract val request: Property<LibraryPlan.Bindings>
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val sources: ConfigurableFileCollection
    @get:OutputDirectory abstract val destination: DirectoryProperty

    init {
        outputs.upToDateWhen {
            request.get().current(destination.get().asFile)
        }
    }

    @TaskAction
    fun generate() {
        request.get().generate(destination.get().asFile)
    }
}

@org.gradle.work.DisableCachingByDefault(because = "Removes obsolete SDK-owned archives from binding modules")
abstract class PruneClassifiers : DefaultTask() {
    @get:Input abstract val classifiers: Property<LibraryPlan.Classifiers>
    @get:Input abstract val archiveDirectories: MapProperty<LibraryBackend, String>

    @TaskAction
    fun prune() {
        classifiers.get().removeObsolete(archiveDirectories.get())
    }
}
