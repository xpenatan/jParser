package com.github.xpenatan.jparser.gradle

import com.github.xpenatan.jparser.builder.Builder
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.*

@CacheableTask
abstract class GenerateGameBindings : DefaultTask() {
    @get:Classpath abstract val apiClasspath: ConfigurableFileCollection
    @get:Classpath abstract val recipes: ConfigurableFileCollection
    @get:OutputDirectory abstract val destination: DirectoryProperty

    @TaskAction
    fun generate() {
        Builder.game(apiClasspath.files).generateBindings(recipes.files, destination.get().asFile)
    }
}
