package com.github.xpenatan.jparser.gradle

import org.gradle.api.Project
import org.gradle.api.artifacts.Configuration
import org.gradle.api.artifacts.component.ComponentIdentifier
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.attributes.Attribute
import org.gradle.api.attributes.AttributeDisambiguationRule
import org.gradle.api.attributes.MultipleCandidatesDetails
import org.gradle.api.attributes.LibraryElements
import org.gradle.api.attributes.Usage
import org.gradle.api.provider.Provider
import org.gradle.kotlin.dsl.named

val bindingTarget: Attribute<String> = Attribute.of("com.github.xpenatan.jparser.target", String::class.java)
internal val cppLibrary: Attribute<String> = Attribute.of("com.github.xpenatan.jparser.cpp-library", String::class.java)
const val bindingsOnly = "bindings"

abstract class PreferBindingClasses : AttributeDisambiguationRule<String> {
    override fun execute(details: MultipleCandidatesDetails<String>) {
        if (details.consumerValue == null && bindingsOnly in details.candidateValues) details.closestMatch(bindingsOnly)
    }
}

fun configureBindingAttributes(project: Project) {
    project.dependencies.attributesSchema.attribute(bindingTarget).disambiguationRules.add(PreferBindingClasses::class.java)
}

/** Reuse the game's selected versions and project substitutions for the native link. */
internal fun Project.cppBindingComponents(apis: Configuration, useStatic: (String) -> Boolean): Provider<Map<ComponentIdentifier, String>> {
    val components = objects.mapProperty(ComponentIdentifier::class.java, String::class.java)
    components.set(providers.provider {
        buildMap {
            for (component in apis.incoming.resolutionResult.allComponents) {
                for (variant in component.variants) {
                    if (variant.attributes.getAttribute(bindingTarget) != bindingsOnly) continue
                    // The Maven artifact ID can identify the backend when the variant has no library attribute.
                    val module = (component.id as? ModuleComponentIdentifier)?.module
                    val name = variant.attributes.getAttribute(cppLibrary)
                        ?: module?.takeIf { it.endsWith("-cpp") }?.removeSuffix("-cpp") ?: continue
                    if (useStatic(name)) put(component.id, name)
                }
            }
        }
    })
    components.finalizeValueOnRead()
    return components
}

internal fun Project.cppStaticArchives(apis: Configuration, components: Provider<Map<ComponentIdentifier, String>>, platform: String) =
    apis.incoming.artifactView {
        withVariantReselection()
        componentFilter { it in components.get() }
        attributes {
            attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
            attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
            attribute(bindingTarget, "$platform-static")
        }
    }.files
