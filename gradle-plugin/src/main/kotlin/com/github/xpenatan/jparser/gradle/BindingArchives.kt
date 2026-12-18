package com.github.xpenatan.jparser.gradle

import com.github.xpenatan.jparser.builder.LibraryArchive
import com.github.xpenatan.jparser.builder.LibraryPlan
import org.gradle.api.Project
import org.gradle.api.artifacts.Configuration
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.bundling.Jar
import org.gradle.kotlin.dsl.register

// Publication and included-build identifiers retain their Gradle and Maven names.
internal fun String.taskSuffix() = replace(Regex("([a-z0-9])([A-Z])"), "$1_$2").replace('-', '_').lowercase()

internal fun sourceBundleTask(part: String) = "shared_bundle_${part.taskSuffix()}"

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
    target: String,
    api: TaskProvider<Jar>,
    binding: TaskProvider<Jar>,
    payloads: List<LibraryPlan.Payload>,
    variants: Map<String, Configuration>
) {
    for ((key, outputs) in payloads.groupBy { it.blockName() to it.platform() }) {
        val (name, platform) = key
        val cross = outputs.first().optional()
        val block = blockPrefix(target, name)
        val prefix = if (cross) "${block}_${platform.taskSuffix()}" else block
        val archives = outputs.map { variants.getValue(it.classifier()).outgoing.artifacts }
        tasks.register("${prefix}_build") {
            group = if (cross) "jParser targets" else "jParser"
            description = "Generates and compiles the $block binding and packages its $platform libraries."
            dependsOn(api, binding, archives)
        }
    }
}
