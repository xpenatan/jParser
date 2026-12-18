package com.github.xpenatan.jparser.gradle

import com.github.xpenatan.jparser.builder.LibraryArchive
import com.github.xpenatan.jparser.builder.LibraryPlan
import org.gradle.api.Project
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.bundling.Jar

fun Jar.includeArchive(archive: LibraryArchive) {
    manifest.attributes(archive.manifestAttributes)
    for (input in archive.inputs) from(input.source) {
        into(input.prefix)
        input.fileName?.let { target -> rename { target } }
    }
}

/** The binding leaf owns the Jar task. The producer supplies its selected SDK payloads. */
class BindingArchives(val register: (LibraryPlan.Payload) -> TaskProvider<Jar>)

fun Project.bindingArchives(register: (LibraryPlan.Payload) -> TaskProvider<Jar>) {
    extensions.add("jParserBindingArchives", BindingArchives(register))
}
