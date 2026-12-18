package com.github.xpenatan.jparser

import java.io.File
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.publish.maven.tasks.PublishToMavenRepository
import org.gradle.api.tasks.bundling.Jar
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.kotlin.dsl.withType

class JParserSdkPlugin : Plugin<Project> {
    override fun apply(project: Project): Unit = with(project) {
        group = rootProject.group

        val revision = providers.environmentVariable("GITHUB_SHA").orElse(
            if (rootProject.file(".git").exists()) providers.exec {
                workingDir(rootDir)
                commandLine("git", "rev-parse", "HEAD")
            }.standardOutput.asText.map { it.trim() }
            else providers.provider { rootProject.version.toString().removeSuffix("-SNAPSHOT") }
        )

        pluginManager.withPlugin("java") {
            tasks.withType<JavaCompile>().configureEach {
                options.release.set(17)
                options.encoding = "UTF-8"
            }
            tasks.withType<Jar>().configureEach {
                isPreserveFileTimestamps = false
                isReproducibleFileOrder = true
                manifest.attributes(mapOf("Implementation-Version" to project.version.toString(), "Build-Commit" to revision.get()))
            }
            val moduleBuild = tasks.named("build")
            rootProject.tasks.named("build") { dependsOn(moduleBuild) }
        }

        // EasyPublishing 0.1.2 wires staging when prepareSnapshot is requested directly.
        // Consumer checks also request it as a dependency, before resolving the local SDK.
        val snapshotRepo = rootProject.layout.buildDirectory.dir("snapshot-deploy")
        val publications = tasks.withType<PublishToMavenRepository>().matching {
            it.name.endsWith("PublicationToEasyPublishingRepository")
        }
        publications.configureEach { mustRunAfter(":cleanSnapshotPublishingStaging") }
        rootProject.tasks.named("prepareSnapshot") {
            dependsOn(providers.provider {
                publications.filter {
                    val url = it.repository.url
                    url.scheme == "file" && File(url) == snapshotRepo.get().asFile
                }
            })
        }
    }
}
