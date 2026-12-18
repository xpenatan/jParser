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
import org.gradle.api.file.FileCollection
import org.gradle.api.provider.Property
import org.gradle.api.tasks.*
import org.gradle.kotlin.dsl.named
import org.gradle.kotlin.dsl.register
import org.gradle.work.DisableCachingByDefault
import java.io.File

@DisableCachingByDefault(because = "Shared JavaScript memory groups use the installed Emscripten toolchain")
abstract class PrepareWebAssets : DefaultTask() {
    @get:Input abstract val format: Property<String>
    @get:Classpath abstract val bindings: ConfigurableFileCollection
    @get:Classpath abstract val runtimes: ConfigurableFileCollection
    @get:Classpath abstract val sharedJs: ConfigurableFileCollection
    @get:OutputDirectory abstract val destination: DirectoryProperty

    @TaskAction fun prepare() {
        Builder.game(bindings.files).prepareWeb(format.get(), runtimes.files, sharedJs.files, destination.get().asFile)
    }
}

internal fun Project.registerWebApplication(runtime: Configuration, sources: File, target: String, jsSdks: FileCollection) {
    val directory = layout.buildDirectory.dir("dist/run")
    val assets = configurations.create("jparserWebRuntimes") {
        isCanBeConsumed = false
        extendsFrom(configurations.getByName("implementation"), configurations.getByName("runtimeOnly"))
        attributes {
            attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
            attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
            attribute(bindingTarget, target)
        }
    }
    val libraries = tasks.register<PrepareWebAssets>("prepareWebAssets") {
        group = "jParser"
        format.set(target)
        bindings.from(runtime)
        runtimes.from(assets)
        sharedJs.from(jsSdks)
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
