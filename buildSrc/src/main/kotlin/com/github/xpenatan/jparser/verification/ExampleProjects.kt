package com.github.xpenatan.jparser.verification

import com.github.xpenatan.jparser.builder.tool.LibraryBackend
import com.github.xpenatan.jparser.gradle.JParserExtension
import org.gradle.api.Project
import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.withType

internal fun Project.configureExampleProjects(checks: VerificationBuilds) {
    val stagingRepository = providers.environmentVariable("TESTLIB_REPOSITORY").orElse(checks.exampleRepo.absolutePath)
    // In the checkout the examples consume the same coordinates as a standalone game, built from local sources.
    val exampleModules = project(":examples").subprojects.filter { it.childProjects.isEmpty() }
    configure(exampleModules) {
        group = path.removePrefix(":").replace(':', '.')
        version = "0.1.0"
        pluginManager.withPlugin("base") {
            val moduleClean = tasks.named("clean")
            rootProject.tasks.named("clean") { dependsOn(moduleClean) }
        }
        pluginManager.withPlugin("com.github.xpenatan.jParser") {
            extensions.configure<PublishingExtension> {
                repositories.maven {
                    name = "staging"
                    url = uri(stagingRepository.get())
                }
            }
        }
    }

    val libraries = exampleModules.filter { it.name == "builder" }.map { evaluationDependsOn(it.path) }.flatMap { builder ->
        val binding = builder.extensions.getByType<JParserExtension>()
        val core = binding.libraryModule(binding.moduleCoreSuffix.get())
        builder.extensions.getByType<PublishingExtension>().publications.withType<MavenPublication>().map {
            val backend = LibraryBackend.values().find { backend -> backend.directory == it.name }
            it to when {
                backend != null -> binding.adapterModule(backend).path
                it.name == "api" -> core.path
                else -> builder.path
            }
        }
    }
    configure(exampleModules) {
        configurations.configureEach {
            resolutionStrategy.dependencySubstitution {
                substitute(module("com.github.xpenatan.jParser:gen-build-tool:${rootProject.version}"))
                    .using(project(":jParser:gen:gen-build-tool"))
                substitute(module("com.github.xpenatan.jParser:jvm:${rootProject.version}"))
                    .using(project(":jParser:runtime:core"))
                substitute(module("com.github.xpenatan.jParser:loader-core:${rootProject.version}"))
                    .using(project(":jParser:loader:loader-core"))
                substitute(module("com.github.xpenatan.jParser:loader-web:${rootProject.version}"))
                    .using(project(":jParser:loader:loader-web"))
                for ((publication, path) in libraries) {
                    val coordinate = "${publication.groupId}:${publication.artifactId}"
                    val owner = project(path)
                    val target = if (!path.endsWith(":builder")) owner else variant(owner) {
                        capabilities { requireCapability(coordinate) }
                    }
                    substitute(module("$coordinate:${publication.version}")).using(target)
                }
            }
        }
    }
}
