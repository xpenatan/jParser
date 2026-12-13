package com.github.xpenatan.jparser.gradle

import com.github.xpenatan.jparser.builder.LibraryBindings
import com.github.xpenatan.jparser.builder.tool.LibraryBackend
import org.gradle.api.provider.MapProperty
import java.io.File
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.*
import org.gradle.work.DisableCachingByDefault

@DisableCachingByDefault(because = "Reads and mutates disposable source copies to verify diagnostics")
abstract class CheckBindings : DefaultTask() {
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val generated: DirectoryProperty
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val publishedSources: ConfigurableFileCollection
    @get:Internal abstract val adapterSources: MapProperty<LibraryBackend, File>

    @TaskAction
    fun verify() {
        LibraryBindings.verify(generated.get().asFile, publishedSources.files, adapterSources.get())
    }
}
