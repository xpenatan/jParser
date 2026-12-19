package com.github.xpenatan.jparser.gradle

import org.gradle.api.Project
import org.gradle.api.attributes.Attribute
import org.gradle.api.attributes.AttributeDisambiguationRule
import org.gradle.api.attributes.MultipleCandidatesDetails

val bindingTarget: Attribute<String> = Attribute.of("com.github.xpenatan.jparser.target", String::class.java)
internal const val localRuntime = "local"
internal val cppLibrary: Attribute<String> = Attribute.of("com.github.xpenatan.jparser.cpp-library", String::class.java)
const val bindingsOnly = "bindings"

abstract class PreferBindingClasses : AttributeDisambiguationRule<String> {
    override fun execute(details: MultipleCandidatesDetails<String>) {
        if (details.consumerValue != null) return
        when {
            localRuntime in details.candidateValues -> details.closestMatch(localRuntime)
            bindingsOnly in details.candidateValues -> details.closestMatch(bindingsOnly)
        }
    }
}

fun configureBindingAttributes(project: Project) {
    project.dependencies.attributesSchema.attribute(bindingTarget).disambiguationRules.add(PreferBindingClasses::class.java)
}
