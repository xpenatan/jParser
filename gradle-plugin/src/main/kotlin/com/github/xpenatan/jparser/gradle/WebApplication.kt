package com.github.xpenatan.jparser.gradle

import com.github.xpenatan.jparser.builder.LibraryArtifacts
import org.gradle.api.Project
import org.gradle.api.artifacts.Configuration
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.file.DuplicatesStrategy
import org.gradle.api.tasks.Exec
import org.gradle.api.tasks.Sync
import org.gradle.kotlin.dsl.register
import java.io.File

internal fun Project.registerWebApplication(runtime: Configuration, sources: File, target: String) {
    val directory = layout.buildDirectory.dir("dist/run")
    val classifiers = runtime.incoming.artifacts.resolvedArtifacts.map { artifacts ->
        artifacts.filter { artifact ->
            val id = artifact.id.componentIdentifier
            artifact.variant.attributes.getAttribute(bindingTarget) == target ||
                (id is ModuleComponentIdentifier && artifact.file.name == "${id.module}-${id.version}-$target.jar") ||
                (id !is ModuleComponentIdentifier && id !is ProjectComponentIdentifier)
        }.map { zipTree(it.file) }
    }
    val assembleWeb = tasks.register<Sync>("assembleWeb") {
        group = "build"
        into(directory)
        duplicatesStrategy = DuplicatesStrategy.FAIL
        from(sources)
        dependsOn(runtime)
        from(classifiers) {
            include("*.js", "*.wasm")
            exclude("*.loader.js")
            includeEmptyDirs = false
        }
        // Older web classifiers stored their Emscripten outputs in a resource directory.
        from({ runtime.files.map { zipTree(it) } }) {
            val assets = LibraryArtifacts.WEB_ASSETS + "/"
            include("${assets}*.js", "${assets}*.wasm")
            exclude("${assets}*.loader.js")
            includeEmptyDirs = false
            eachFile { path = path.removePrefix(assets) }
        }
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
