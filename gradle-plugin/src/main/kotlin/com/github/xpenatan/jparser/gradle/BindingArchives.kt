package com.github.xpenatan.jparser.gradle

import com.github.xpenatan.jparser.builder.Builder
import com.github.xpenatan.jparser.builder.LibraryArchive
import com.github.xpenatan.jparser.builder.LibraryTask
import java.io.File
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.artifacts.Configuration
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.bundling.Jar
import org.gradle.kotlin.dsl.register

// Publication and included-build identifiers retain their Gradle and Maven names.
internal fun String.taskSuffix() = replace(Regex("([a-z0-9])([A-Z])"), "$1_$2").replace('-', '_').lowercase()

internal fun sourceBundleTask(part: String) = "${part.taskSuffix()}_bundle"

internal fun Jar.includeArchive(archive: LibraryArchive) {
    manifest.attributes(archive.manifestAttributes)
    for (input in archive.inputs) from(input.source) {
        into(input.prefix)
        input.fileName?.let { target -> rename { target } }
    }
}

internal fun blockPrefix(target: String, name: String) = if (name.isEmpty()) target else "${target}_$name"

/** One build per named block and target, even when C++ requests both linkages. */
internal fun Project.registerBindingBuilds(
    builds: List<LibraryTask>,
    api: TaskProvider<Jar>,
    binding: TaskProvider<Jar>,
    variants: Map<String, Configuration>,
    projects: Map<String, TaskProvider<GenerateCMake>>,
    localJar: File?
) {
    val androidAbi = providers.gradleProperty("androidAbi")
    val iosTarget = providers.gradleProperty("iosTarget")
    for (build in builds) {
        val inputs by lazy { build.select(androidAbi.orNull, iosTarget.orNull) }
        tasks.register(build.name()) {
            group = build.group()
            description = "Generates and compiles the ${build.name()} binding and packages its libraries."
            val required = build.requests().first().build().hostRequirement()
            if (required == null) {
                val archives = inputs.map { variants.getValue(it.classifier(build.backend())).outgoing.artifacts }
                dependsOn(api, binding, archives)
                if (localJar != null && inputs.singleOrNull()?.platform() == Builder.hostPlatform()) {
                    // This lifecycle task runs even when the requested classifier is up to date.
                    val source = archives.single().first().file
                    doLast { source.copyTo(localJar, overwrite = true) }
                }
            } else {
                val message = "${build.name()} requires $required on the build host."
                description += " $message"
                doLast { throw GradleException(message) }
            }
        }
        if (build.generateTask()) {
            tasks.register(build.generateName()) {
                group = build.group()
                description = "Generates sources and CMake projects for ${build.name()} without compiling."
                dependsOn(inputs.map { projects.getValue(it.producerTask()) })
            }
        }
    }
}
