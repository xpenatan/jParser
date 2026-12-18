package com.github.xpenatan.jparser.gradle

import com.github.xpenatan.jparser.builder.Builder
import com.github.xpenatan.jparser.builder.NativeVariant
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.*
import org.gradle.work.DisableCachingByDefault

@DisableCachingByDefault(because = "The CMake hook records absolute SDK paths")
abstract class PrepareGameSdk : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.NAME_ONLY) abstract val archives: ConfigurableFileCollection
    @get:Classpath abstract val apiClasspath: ConfigurableFileCollection
    @get:Input abstract val targetPlatform: Property<String>
    @get:Input abstract val variant: Property<NativeVariant>
    @get:Input abstract val libraryLinkage: MapProperty<String, String>
    @get:Input abstract val requiredFeatures: MapProperty<String, String>
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val bindings: DirectoryProperty
    @get:OutputDirectory abstract val destination: DirectoryProperty

    @TaskAction
    fun prepare() {
        Builder.game(apiClasspath.files).prepareSdk(targetPlatform.get(), variant.get(), archives.files, bindings.get().asFile,
            destination.get().asFile, libraryLinkage.get(), requiredFeatures.get())
    }
}
