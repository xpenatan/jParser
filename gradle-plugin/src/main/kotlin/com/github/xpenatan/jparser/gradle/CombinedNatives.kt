package com.github.xpenatan.jparser.gradle

import com.github.xpenatan.jparser.builder.Builder
import com.github.xpenatan.jparser.builder.tool.LibraryBackend
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.*
import org.gradle.work.DisableCachingByDefault

@DisableCachingByDefault(because = "CMake imports reference the local SDK files")
abstract class GenerateCombinedCMake : DefaultTask() {
    @get:Classpath abstract val apiClasspath: ConfigurableFileCollection
    @get:Classpath abstract val recipes: ConfigurableFileCollection
    @get:Classpath abstract val archives: ConfigurableFileCollection
    @get:Input abstract val backend: Property<LibraryBackend>
    @get:Input abstract val outputName: Property<String>
    @get:Input abstract val platform: Property<String>
    @get:OutputDirectory abstract val destination: DirectoryProperty

    @TaskAction fun generate() {
        Builder.game(apiClasspath.files).generateCombinedCMake(outputName.get(), backend.get(),
            recipes.files, archives.files, destination.get().asFile)
    }
}

@DisableCachingByDefault(because = "Uses the local native compiler")
abstract class AssembleCombinedNatives : DefaultTask() {
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val cmakeProject: DirectoryProperty
    @get:OutputFile abstract val runtimeJar: RegularFileProperty

    @TaskAction fun assemble() {
        Builder.game(emptyList()).buildCombinedNatives(cmakeProject.get().asFile, temporaryDir, runtimeJar.get().asFile)
    }
}
