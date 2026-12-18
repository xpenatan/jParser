package com.github.xpenatan.jparser.gradle

import com.github.xpenatan.jparser.builder.tool.LibraryBackend
import com.github.xpenatan.jparser.builder.Builder
import com.github.xpenatan.jparser.builder.LibraryReference
import com.github.xpenatan.jparser.builder.game.GameBuilder
import com.github.xpenatan.jparser.builder.NativeVariant
import org.gradle.api.Action
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.Configuration
import org.gradle.api.artifacts.ExternalModuleDependency
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.attributes.Attribute
import org.gradle.api.attributes.LibraryElements
import org.gradle.api.attributes.Usage
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.SourceSet
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.kotlin.dsl.create
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.named
import org.gradle.kotlin.dsl.project
import org.gradle.kotlin.dsl.register

class JParserConsumerPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        project.pluginManager.apply("java")
        project.configureConsumer()
    }
}

private fun Project.configureConsumer() {
    val game = extensions.create<GameExtension>("jParser")
    configureBindingAttributes(project)
    game.nativeTarget.convention(Builder.hostPlatform())
    game.combinedOutputName.convention("game_native")
    game.useCombinedRuntime.convention(false)
    game.sourceSet.convention("cpp")
    game.sourceBuilds.convention(emptyMap())
    game.sourceProjects.convention(emptyMap())
    game.libraryLinkage.convention(emptyMap())
    game.requiredFeatures.convention(emptyMap())

    val libraryApis = configurations.create("jparserLibraryApis") {
        isCanBeConsumed = false
        extendsFrom(configurations.getByName("implementation"), configurations.getByName("compileOnly"))
        attributes.attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_API))
        attributes.attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
    }

    // Maven APIs carry markers inside their JARs. In this build, the selected producer
    // projects expose the same coordinates before their JAR tasks have run.
    fun libraryInputs(name: String, part: String, sourcePart: (String) -> String = { part },
                      bindingClassifier: Provider<String>? = null, includeLibrary: (String) -> Boolean = { true },
                      includeReference: (LibraryReference) -> Boolean = { true }, coordinate: (LibraryReference) -> String): Configuration {
        return configurations.create(name) {
            isCanBeConsumed = false
            isTransitive = bindingClassifier != null
            if (bindingClassifier != null) attributes.attributeProvider(bindingTarget, bindingClassifier)
            attributes.attribute(Attribute.of("com.github.xpenatan.jparser.artifact", String::class.java), part)
            attributes.attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
            defaultDependencies {
                // Discovery already visits every API, including per-library linkage overrides.
                fun discovered(reference: LibraryReference) =
                    (project.dependencies.create(coordinate(reference)) as ExternalModuleDependency).apply { isTransitive = false }
                val packages = libraryApis.incoming.artifactView { componentFilter { it !is ProjectComponentIdentifier } }.files
                for (reference in Builder.game(packages.files).libraries()) {
                    if (!includeReference(reference) || !includeLibrary(reference.library) || reference.library in game.sourceBuilds.get()) continue
                    add(discovered(reference))
                }
                val graph = libraryApis.incoming.resolutionResult
                val currentBuild = (graph.rootComponent.get().id as ProjectComponentIdentifier).build
                for (component in graph.allComponents) {
                    val id = component.id as? ProjectComponentIdentifier ?: continue
                    if (id.build != currentBuild) continue
                    val producer = rootProject.findProject(id.projectPath)
                    val marker = producer?.extensions?.findByName("jparserLibraryCoordinates") as? Map<*, *> ?: continue
                    val reference = LibraryReference.fromMarker(marker)
                    if (!includeReference(reference) || !includeLibrary(reference.library) || reference.library in game.sourceBuilds.get()) continue
                    val builderPath = marker["builderPath"] as? String
                    if (builderPath == null) add(discovered(reference))
                    else add(project.dependencies.project(builderPath).apply {
                        isTransitive = false
                        capabilities { requireCapability(coordinate(reference).substringBeforeLast(':')) }
                    })
                }
                for ((library, buildName) in game.sourceBuilds.get()) {
                    if (!includeLibrary(library)) continue
                    val included = gradle.includedBuild(buildName)
                    val localPart = sourcePart(library)
                    val path = game.sourceProjects.get().getOrDefault(library, ":builder")
                    val directory = included.projectDir.resolve(path.removePrefix(":").replace(':', '/'))
                    val bundle = project.files(directory.resolve("build/jparser-source/$localPart/bundle.jar"))
                    val task = path.trimEnd(':') + ":assembleJParserSource" + localPart.replaceFirstChar(Char::uppercaseChar)
                    bundle.builtBy(included.task(task))
                    add(project.dependencies.create(bundle))
                }
            }
        }
    }

    val staticVariant = NativeVariant.STATIC
    fun releaseVariant(library: String) = staticVariant.select(library, game.libraryLinkage.get())
    val cppComponents = cppBindingComponents(libraryApis) { library ->
        releaseVariant(library) == staticVariant && library !in game.sourceBuilds.get()
    }
    val staticSdks = libraryInputs("jparserStaticSdks", staticVariant.sourcePart, { releaseVariant(it).sourcePart(game.nativeTarget.get()) },
        bindingClassifier = game.nativeTarget.map { "$it-static" }, includeLibrary = { it !in cppComponents.get().values }) {
        it.sdkCoordinate(releaseVariant(it.library), game.nativeTarget.get())
    }
    var cppGame = false
    var explicitStaticInputs = false
    val recipeArtifacts = libraryInputs("jparserRecipes", "recipe", includeLibrary = {
        !cppGame || game.libraryLinkage.get()[it] == "shared" || (!explicitStaticInputs && it !in cppComponents.get().values)
    }, coordinate = LibraryReference::getRecipeCoordinate)
    val generate = tasks.register<GenerateGameBindings>("generateJNativeBindings") {
        apiClasspath.from(libraryApis)
        recipes.from(recipeArtifacts)
        destination.set(layout.buildDirectory.dir("generated/jparser/jnative"))
    }
    val attach = Action<SourceSet> {
        java.srcDir(generate.map { it.destination.get().dir("java") })
        libraryApis.extendsFrom(configurations.getByName(implementationConfigurationName), configurations.getByName(compileOnlyConfigurationName))
    }
    extensions.add("jparserAttachSourceSet", attach)

    val separateRuntime = configurations.dependencyScope("jparserPerLibraryRuntime")
    val combinedBindings = configurations.dependencyScope("jparserCombinedBindings")
    configurations.named("compileOnly") { extendsFrom(combinedBindings.get()) }
    val combinedRuntime = configurations.create("jparserCombinedRuntimeClasspath") {
        attributes.attribute(bindingTarget, bindingsOnly)
        isCanBeConsumed = false
        extendsFrom(configurations.getByName("implementation"), configurations.getByName("runtimeOnly"), combinedBindings.get())
        attributes.attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attributes.attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
    }

    afterEvaluate {
        val backend = game.combinedBackend.orNull
        val webSources = game.webSources
        if (webSources != null) {
            require(backend == null && !game.useCombinedRuntime.get()) { "Web applications load per-library Emscripten runtimes." }
            val runtime = configurations.getByName("runtimeClasspath")
            val target = game.nativeTarget.get()
            runtime.attributes.attribute(bindingTarget, bindingsOnly)
            val sharedJs = if (NativeVariant.webRuntime(target) == NativeVariant.WEB_JS) {
                libraryInputs("jparserSharedJsSdks", NativeVariant.WEB_JS_STATIC.sourcePart,
                    includeReference = { it.sharedWebMemory() }) { it.sdkCoordinate(NativeVariant.WEB_JS_STATIC) }
            } else files()
            registerWebApplication(runtime, webSources, target, sharedJs)
            return@afterEvaluate
        }
        if (backend != null) {
            require(backend == LibraryBackend.JNI || backend == LibraryBackend.FFM) { "Combined native linking requires JNI or FFM." }
            val sdks = libraryInputs("jparserCombinedSdks", NativeVariant.STATIC.sourcePart) { it.sdkCoordinate(NativeVariant.STATIC) }
            val cmake = tasks.register<GenerateCombinedCMake>("generateCombinedCMake") {
                group = "jParser"
                apiClasspath.from(libraryApis)
                recipes.from(recipeArtifacts)
                archives.from(sdks)
                this.backend.set(backend)
                outputName.set(game.combinedOutputName)
                platform.set(Builder.hostPlatform())
                destination.set(layout.buildDirectory.dir("cmake/combined"))
            }
            val bundle = tasks.register<AssembleCombinedNatives>("assembleCombinedNatives") {
                group = "jParser"
                cmakeProject.set(cmake.flatMap { it.destination })
                val target = Builder.hostPlatform()
                runtimeJar.set(layout.buildDirectory.file(game.combinedOutputName.map { "libs/$it-runtime-$target.jar" }))
            }
            val payload = files(bundle.flatMap { it.runtimeJar })
            dependencies.add(combinedRuntime.name, payload)
            val runtime = configurations.getByName("runtimeClasspath")
            runtime.attributes.attribute(bindingTarget, if (game.useCombinedRuntime.get()) bindingsOnly else game.nativeTarget.get())
            if (game.useCombinedRuntime.get()) {
                configurations.named("runtimeOnly") { extendsFrom(combinedBindings.get()) }
                dependencies.add("runtimeOnly", payload)
            }
            else runtime.extendsFrom(separateRuntime.get())
            return@afterEvaluate
        }
        val cpp = extensions.getByType<SourceSetContainer>().maybeCreate(game.sourceSet.get())
        if (cpp.implementationConfigurationName != "implementation") {
            configurations.named(cpp.implementationConfigurationName) { extendsFrom(configurations.getByName("implementation")) }
        }
        attach.execute(cpp)
        cppGame = true
        explicitStaticInputs = staticSdks.dependencies.isNotEmpty()
        val platform = game.nativeTarget.get()
        val cppArchives = cppStaticArchives(libraryApis, cppComponents, platform)
        val releaseSdks = if (explicitStaticInputs) staticSdks else staticSdks + cppArchives
        if (recipeArtifacts.dependencies.isEmpty()) generate.configure {
            recipes.from(if (explicitStaticInputs) staticSdks else cppArchives)
        }
        for (variant in GameBuilder.cppVariants(platform, game.libraryLinkage.get())) {
            val label = variant.taskSuffix
            fun selected(library: String) = variant.select(library, game.libraryLinkage.get())
            val sdk = if (variant == NativeVariant.STATIC || variant == NativeVariant.WEB_STATIC) releaseSdks else libraryInputs("jparser${label}Sdks", variant.sourcePart, { selected(it).sourcePart }) {
                it.sdkCoordinate(selected(it.library))
            }
            tasks.register<PrepareGameSdk>("prepareJNative${label}Sdk") {
                archives.from(sdk)
                bindings.set(generate.flatMap { it.destination })
                apiClasspath.from(libraryApis)
                this.variant.set(variant)
                targetPlatform.set(platform)
                libraryLinkage.set(game.libraryLinkage)
                requiredFeatures.set(game.requiredFeatures)
                destination.set(layout.buildDirectory.dir("jparser/${variant.directoryName}"))
            }
        }
    }
}
