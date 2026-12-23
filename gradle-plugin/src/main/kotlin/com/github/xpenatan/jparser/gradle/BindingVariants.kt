package com.github.xpenatan.jparser.gradle

import org.gradle.api.Project
import org.gradle.api.attributes.Attribute
import org.gradle.api.attributes.AttributeDisambiguationRule
import org.gradle.api.attributes.LibraryElements
import org.gradle.api.attributes.MultipleCandidatesDetails
import org.gradle.api.component.AdhocComponentWithVariants
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.bundling.Jar
import org.gradle.kotlin.dsl.named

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

// Gradle looks up an explicit classifier on the selected runtime variant in a composite build.
internal fun Project.exposeWebClassifier(runtime: String, classifier: String, archive: TaskProvider<Jar>) {
    val elements = configurations.getByName(runtime)
    val local = "local-$classifier"
    elements.outgoing.variants.create(local) {
        attributes.attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named("native-$classifier"))
        artifact(archive)
    }
    // The primary native variant already owns publication of this classifier.
    if (runtime == "runtimeElements") {
        val java = components.getByName("java") as AdhocComponentWithVariants
        java.withVariantsFromConfiguration(elements) {
            if (configurationVariant.name == local) skip()
        }
    }
}
