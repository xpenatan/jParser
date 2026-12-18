package com.github.xpenatan.jparser.gradle

import com.github.xpenatan.jparser.builder.Builder
import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.artifacts.Configuration
import org.gradle.api.attributes.LibraryElements
import org.gradle.api.attributes.Usage
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.DuplicatesStrategy
import org.gradle.api.tasks.*
import org.gradle.kotlin.dsl.named
import org.gradle.kotlin.dsl.register
import java.io.File

@CacheableTask
abstract class PrepareWebAssets : DefaultTask() {
    @get:Classpath abstract val bindings: ConfigurableFileCollection
    @get:Classpath abstract val runtimes: ConfigurableFileCollection
    @get:OutputDirectory abstract val destination: DirectoryProperty

    @TaskAction fun prepare() {
        Builder.game(bindings.files).prepareWeb(runtimes.files, destination.get().asFile)
    }
}

internal fun Project.registerWebApplication(runtime: Configuration, sources: File) {
    val directory = layout.buildDirectory.dir("dist/run")
    val assets = configurations.create("jparserWebRuntimes") {
        isCanBeConsumed = false
        extendsFrom(configurations.getByName("implementation"), configurations.getByName("runtimeOnly"))
        attributes {
            attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
            attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
            attribute(bindingTarget, "wasm")
        }
    }
    val libraries = tasks.register<PrepareWebAssets>("prepareWebAssets") {
        group = "jParser"
        bindings.from(runtime)
        runtimes.from(assets)
        destination.set(layout.buildDirectory.dir("jparser/web"))
    }
    val assembleWeb = tasks.register<Sync>("assembleWeb") {
        group = "build"
        into(directory)
        duplicatesStrategy = DuplicatesStrategy.FAIL
        from(sources)
        from(libraries)
    }
    tasks.named("assemble") { dependsOn(assembleWeb) }
    tasks.register<Exec>("run") {
        group = "application"
        description = "Serves the Emscripten application on localhost."
        dependsOn(assembleWeb)
        val server = if (System.getProperty("os.name").startsWith("Windows")) "jwebserver.exe" else "jwebserver"
        val port = providers.gradleProperty("webPort").getOrElse("8000")
        commandLine(File(System.getProperty("java.home"), "bin/$server"), "-b", "127.0.0.1", "-p", port, "-d", directory.get().asFile)
    }
}
