package com.github.xpenatan.jparser.gradle

import com.github.xpenatan.jparser.builder.Builder
import com.github.xpenatan.jparser.builder.LibraryArtifacts
import com.github.xpenatan.jparser.builder.tool.LibraryBackend
import com.github.xpenatan.jparser.builder.LibraryArchive
import com.github.xpenatan.jparser.builder.LibraryPlan
import com.github.xpenatan.jparser.builder.ModuleJavaSources
import com.github.xpenatan.jparser.builder.NativeVariant
import java.io.File
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.Configuration
import org.gradle.api.attributes.Category
import org.gradle.api.attributes.LibraryElements
import org.gradle.api.attributes.Usage
import org.gradle.api.attributes.java.TargetJvmVersion
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.gradle.api.tasks.Delete
import org.gradle.api.tasks.Sync
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.bundling.Jar
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.kotlin.dsl.create
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.named
import org.gradle.kotlin.dsl.register

class JParserPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        project.pluginManager.apply("java-library")
        project.pluginManager.apply("maven-publish")
        val binding = project.extensions.create<JParserExtension>("jParser", project)
        project.afterEvaluate { configureLibrary(binding) }
    }
}

private fun Project.configureLibrary(binding: JParserExtension) {
    val sdk = binding.sdk()
    val plan = sdk.plan()
    val selection = plan.bindings()
    val library = selection.definition()
    val backends = selection.sources().keys
    val additionalTargets = providers.gradleProperty("jParserPublishTargets").orNull.orEmpty().split(',').map { it.trim() }
    val id = library.library()
    val reference = sdk.publication.reference(id)
    val publicationGroup = sdk.publication.group
    val apiArtifact = sdk.publication.apiArtifact
    val version = sdk.publication.version
    val platform = Builder.hostPlatform()
    val builder = project
    val core = binding.coreModule()
    val coreJava = selection.core()
    val adapterRoots = selection.sources()
    val prune = tasks.register<PruneClassifiers>("api_prune_classifiers") {
        classifiers.set(plan.classifiers())
        for (backend in LibraryBackend.values()) {
            val module = binding.adapterModule(backend)
            archiveDirectories.put(backend, module.layout.buildDirectory.dir("libs").map { it.asFile.absolutePath })
        }
    }
    // Source-only exports must leave previously built artifacts untouched.
    val generate = tasks.register<GenerateBindings>("api_generate_sources") {
        request.set(selection)
        library.idl()?.let { sources.from(builder.file(it)) }
        sources.from(builder.fileTree(library.base()) { include("**/*.java") })
        destination.set(plan.generatedDirectory())
    }
    val output = generate.flatMap { it.destination }
    val artifacts = generate.map { plan.artifacts(it.destination.get().asFile) }
    // Gradle queries source roots during dependency resolution, before generation runs.
    fun generatedSources(path: String) = generate.map { it.destination.get().dir(path) }
    core.pluginManager.apply("java-library")
    val api = core.extensions.getByType<JavaPluginExtension>().sourceSets.getByName("main")
    if (coreJava !in api.java.srcDirs) api.java.srcDir(coreJava)
    core.tasks.named(api.compileJavaTaskName) { dependsOn(generate) }
    core.tasks.named("javadoc") { dependsOn(generate) }
    api.resources.srcDir(generatedSources(LibraryArtifacts.API_RESOURCES))
    val apiJar = core.tasks.named<Jar>("jar") { archiveBaseName.set(apiArtifact) }
    val apiDependencies = plan.apiDependencies(binding.toolVersion)
    apiDependencies.forEach { core.dependencies.add("api", it) }

    fun publishArtifact(name: String, artifactName: String, jar: TaskProvider<Jar>,
                        requires: List<String> = emptyList(), sources: TaskProvider<Jar>? = null) {
        val label = name.replaceFirstChar(Char::uppercaseChar)
        if (name == "recipe" || name.startsWith("native")) {
            tasks.register<Sync>(sourceBundleTask(name)) {
                from(jar.flatMap { it.archiveFile })
                rename { "bundle.jar" }
                into(layout.buildDirectory.dir("jparser-source/$name"))
            }
        }
        val requirements = configurations.dependencyScope("jparser${label}Requirements")
        requires.forEach { dependencies.add(requirements.name, it) }
        configurations.consumable("jparser${label}Elements") {
            extendsFrom(requirements.get())
            attributes.attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
            outgoing.artifact(jar)
            outgoing.capability("$publicationGroup:$artifactName:$version")
        }
        extensions.getByType<PublishingExtension>().publications.create<MavenPublication>(name) {
            groupId = publicationGroup
            artifactId = artifactName
            artifact(jar)
            if (sources != null) artifact(sources)
            if (requires.isNotEmpty()) pom.withXml {
                val root = asElement()
                fun element(name: String) = root.ownerDocument.createElementNS(root.namespaceURI, name)
                val dependencies = root.appendChild(element("dependencies"))
                for (coordinate in requires) {
                    val (group, artifact, version) = coordinate.split(':')
                    val node = dependencies.appendChild(element("dependency"))
                    for ((key, value) in listOf("groupId" to group, "artifactId" to artifact, "version" to version, "scope" to "compile")) {
                        node.appendChild(element(key)).textContent = value
                    }
                }
            }
        }
    }

    fun sourcesJar(part: String, contents: Jar.() -> Unit) = tasks.register<Jar>("${part}_sources_jar") {
        archiveBaseName.set("$id-$part")
        archiveClassifier.set("sources")
        contents()
    }

    publishArtifact("api", apiArtifact, apiJar, apiDependencies, sourcesJar("api") {
        dependsOn(generate)
        from(api.allSource)
    })
    val recipeJar = tasks.register<Jar>("recipe_jar") {
        archiveBaseName.set(reference.recipeArtifact)
        dependsOn(generate)
        includeArchive(artifacts.get().recipe())
    }
    publishArtifact("recipe", reference.recipeArtifact, recipeJar)
    val headersJar = tasks.register<Jar>("headers_jar") {
        archiveBaseName.set("$id-headers")
        dependsOn(generate)
        includeArchive(artifacts.get().headers())
        // A prebuilt SDK may already include a generated header. Match LibraryArchive.write.
        val headers = mutableMapOf<String, File>()
        eachFile {
            if (!LibraryArchive.includeEntry(headers, path, file)) exclude()
        }
    }
    publishArtifact("headers", "$id-headers", headersJar)

    val nativeTasks = mutableMapOf<String, TaskProvider<NativeBuild>>()
    val projects = mutableMapOf<String, TaskProvider<GenerateCMake>>()
    val exports = plan.tasks().filter { it.generateTask() }.flatMap { it.requests() }.toSet()
    for (nativeRequest in plan.requests() + exports.filter { it.foreignDesktop() }) {
        val native = nativeRequest.build()
        val variant = nativeRequest.variant()
        val label = nativeRequest.label()
        val mode = variant.linkage
        val component = nativeRequest.component()
        val requiredSdks = nativeRequest.dependencies()
        fun NativeProjectTask.nativeInputs(classpath: Configuration?) {
            builderDirectory.set(layout.projectDirectory)
            generated.set(output)
            request.set(native)
            prebuiltFiles.from(native.prebuiltFiles(builder.projectDir))
            nativeProjects.from(native.sourceDirectories(builder.projectDir))
            if (classpath != null) dependencySdks.from(classpath)
            hostPlatform.set(platform)
        }
        fun cmake(action: String, classpath: Configuration?) =
            tasks.register<GenerateCMake>(nativeRequest.taskName(action)) {
                description = "Writes the configured $label CMake project for $id."
                nativeInputs(classpath)
                destination.fileValue(if (classpath == null) nativeRequest.exportProject() else nativeRequest.project())
            }
        if (nativeRequest.foreignDesktop()) {
            projects[nativeRequest.producerTask()] = cmake("export_cmake", null)
            continue
        }
        val classpath = configurations.create("jparser${label}Dependencies") { isCanBeConsumed = false }
        nativeRequest.prerequisites().forEach { dependencies.add(classpath.name, it) }
        val projectFiles = cmake("generate_cmake", classpath)
        if (nativeRequest in exports) {
            projects[nativeRequest.producerTask()] = if (nativeRequest.prerequisites().isEmpty()) projectFiles
                else cmake("export_cmake", null)
        }
        val task = tasks.register<NativeBuild>(nativeRequest.producerTask()) {
            dependsOn(prune)
            description = "Builds the $label native SDK for $id."
            nativeInputs(classpath)
            cmakeProject.set(projectFiles.flatMap { it.destination })
            workDirectory.fileValue(nativeRequest.work())
            destination.fileValue(nativeRequest.install())
        }
        nativeTasks[label] = task
        if (mode != "web") {
            val artifact = "$id-$component"
            val jar = tasks.register<Jar>(nativeRequest.taskName("package") + "_sdk") {
                archiveBaseName.set(artifact)
                from(task.flatMap { it.destination })
            }
            publishArtifact("native$label", artifact, jar, requiredSdks)
        }
    }

    backends.map(binding::adapterModule).distinct().forEach(::configureBindingAttributes)
    for (backend in backends) {
        val target = backend.directory
        val owner = binding.adapterModule(backend)
        owner.pluginManager.apply("java-library")
        val java = owner.extensions.getByType<JavaPluginExtension>()
        val source = if (owner == builder) java.sourceSets.create(target) else java.sourceSets.getByName("main")
        val adapterRoot = adapterRoots.getValue(backend)
        if (adapterRoot !in source.java.srcDirs) source.java.srcDir(adapterRoot)
        owner.tasks.named<JavaCompile>(source.compileJavaTaskName) {
            dependsOn(generate)
        }
        source.resources.srcDir(generatedSources(LibraryArtifacts.API_RESOURCES))

        val bindingDependencies = plan.dependencies(backend, binding.toolVersion, binding.teaVmVersion, defaultJNativeVersion)
        val upstream = bindingDependencies.upstream()
        val requirements = bindingDependencies.api()
        val runtime = bindingDependencies.runtime()
        val scope = if (owner == builder) source.implementationConfigurationName else "api"
        requirements.forEach { owner.dependencies.add(scope, it) }
        runtime.forEach { owner.dependencies.add(source.implementationConfigurationName, it) }

        val artifact = "$id-$target"
        val jar = if (owner == builder) tasks.register<Jar>("${target}_jar") { from(source.output) } else owner.tasks.named<Jar>("jar")
        jar.configure {
            archiveBaseName.set(artifact)
            dependsOn(generate)
            includeArchive(plan.artifacts().adapterResources(backend))
        }
        val component = binding.componentFactory.adhoc("jparser" + target.replaceFirstChar(Char::uppercaseChar))
        components.add(component)

        fun configureVariant(elements: Configuration, usage: String, includeBinding: Boolean, dependencies: List<String>) {
            val declarations = owner.configurations.dependencyScope("${elements.name}Dependencies")
            dependencies.forEach { owner.dependencies.add(declarations.name, it) }
            elements.extendsFrom(declarations.get())
            elements.attributes {
                attribute(Usage.USAGE_ATTRIBUTE, objects.named(usage))
                attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
                attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
                if (includeBinding) {
                    val compile = owner.tasks.named<JavaCompile>(source.compileJavaTaskName)
                    attributeProvider(TargetJvmVersion.TARGET_JVM_VERSION_ATTRIBUTE, owner.provider {
                        compile.get().options.release.orNull ?: java.targetCompatibility.majorVersion.toInt()
                    })
                }
            }
            if (includeBinding) elements.outgoing.artifact(jar)
            if (owner == builder) elements.outgoing.capability("$publicationGroup:$artifact:$version")
        }
        if (owner != builder) evaluationDependsOn(owner.path)
        val desktop = backend == LibraryBackend.JNI || backend == LibraryBackend.FFM
        val localDesktop = desktop && owner != builder
        // The local runtime includes the host archive. Publish the portable Java runtime separately.
        if (localDesktop) owner.configurations.getByName("runtimeElements").attributes.attribute(bindingTarget, localRuntime)
        for ((name, usage) in listOf("api" to Usage.JAVA_API, "runtime" to Usage.JAVA_RUNTIME)) {
            val elements = if (owner == builder || (localDesktop && name == "runtime")) {
                owner.configurations.consumable(target + name.replaceFirstChar(Char::uppercaseChar) + "Elements").get().also {
                    it.attributes.attribute(bindingTarget, bindingsOnly)
                    configureVariant(it, usage, true, if (name == "api") requirements else requirements + runtime)
                }
            } else owner.configurations.getByName("${name}Elements").also {
                it.attributes.attribute(bindingTarget, bindingsOnly)
            }
            if (backend == LibraryBackend.CPP) elements.attributes.attribute(cppLibrary, id)
            component.addVariantsFromConfiguration(elements) {
                if (configurationVariant.attributes.getAttribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE)?.name == LibraryElements.JAR)
                    mapToMavenScope(if (name == "api") "compile" else "runtime")
                else skip()
            }
        }
        val payloads = plan.payloads(backend)
        // Keep publication archives separate from the last desktop build installed for local runs.
        val hostBuilds = payloads.filter { it.platform() == platform }.map { it.blockName() }
        val localJar = if (localDesktop && hostBuilds.toSet() == setOf("debug", "release")) {
            owner.layout.buildDirectory.file("libs/$artifact-$version-$platform.jar").get().asFile.also {
                owner.configurations.getByName("runtimeElements").outgoing.artifact(it)
            }
        } else null
        fun registerArchive(payload: LibraryPlan.Payload, elements: Configuration,
                            taskName: String, classifier: String, archive: LibraryArchive): TaskProvider<Jar> {
            val producer = tasks.named(payload.producerTask())
            val host = payload.platform() == platform
            if (owner != builder && taskName in owner.tasks.names) {
                val declared = owner.tasks.named<Jar>(taskName) {
                    if (localJar != null && host) destinationDirectory.set(owner.layout.buildDirectory.dir("classifiers"))
                    dependsOn(producer)
                    manifest.attributes(archive.manifestAttributes)
                }
                elements.outgoing.artifact(declared)
                return declared
            }
            // Keep the SDK layout for standalone builders and undeclared targets.
            val nativeJar = owner.tasks.register<Jar>(taskName) {
                if (localJar != null && host) destinationDirectory.set(owner.layout.buildDirectory.dir("classifiers"))
                dependsOn(producer)
                archiveBaseName.convention(artifact)
                archiveVersion.set(version)
                archiveClassifier.set(classifier)
                includeArchive(archive)
            }
            elements.outgoing.artifact(nativeJar)
            if (localJar == null && localDesktop && host && payload.classifier() == payload.baseClassifier()) {
                jar.configure { mustRunAfter(nativeJar) }
                owner.configurations.getByName("runtimeElements").outgoing.artifact(owner.providers.provider { nativeJar.get().archiveFile.get().asFile })
            }
            return nativeJar
        }
        fun publishNativeVariant(classifier: String, elements: Configuration) {
            val sharedTarget = if (backend == LibraryBackend.CPP) "$platform-shared" else platform
            val payload = payloads.firstOrNull { it.classifier() == classifier }
            if ((desktop || backend == LibraryBackend.CPP) && payload?.baseClassifier() == sharedTarget) {
                val imported = plan.requests().first { it.producerTask() == payload.producerTask() }.build().prebuilt
                if (imported["kind"] == "shared") {
                    val binary = builder.file(imported.getValue("file"))
                    registerArchive(payload, elements, "${blockPrefix(target, payload.blockName())}_prebuilt_jar",
                        "$classifier-prebuilt", plan.artifacts().prebuiltRuntime(binary, platform))
                }
            }
            configureVariant(elements, Usage.JAVA_RUNTIME, desktop, if (desktop) requirements + runtime else upstream)
            component.addVariantsFromConfiguration(elements) {
                mapToMavenScope("runtime")
                mapToOptional()
            }
        }
        val variants = owner.configurations.filter {
            it.isCanBeConsumed && (owner != builder || it.name.startsWith("${target}Native-"))
        }.mapNotNull { elements ->
            val classifier = elements.attributes.getAttribute(bindingTarget)
            if (classifier == null || classifier == bindingsOnly || classifier == localRuntime) null else classifier to elements
        }.toMap().toMutableMap()
        val optional = mutableSetOf<String>()
        for (payload in payloads) {
            val classifier = payload.classifier()
            if (payload.optional() && payload.platform() !in additionalTargets && classifier !in additionalTargets) {
                optional += classifier
            }
            // A builder can supply an imported or custom variant in place of a default archive.
            if (classifier in variants) continue
            val primary = plan.requests().first { it.producerTask() == payload.producerTask() }.primary()
            val block = if (primary) target else blockPrefix(target, payload.blockName())
            val suffix = if (payload.optional()) payload.baseClassifier().taskSuffix() else payload.name().taskSuffix()
            val taskName = "${block}_${suffix}_jar"
            val name = if (owner == builder || !primary) "${target}Native-${classifier}Elements" else "${payload.name()}Natives"
            val elements = owner.configurations.consumable(name) {
                attributes.attribute(bindingTarget, classifier)
            }.get()
            variants[classifier] = elements
            val nativeJar = registerArchive(payload, elements, taskName, classifier, payload.archive())
            if (backend == LibraryBackend.WEB) {
                val runtime = if (owner == builder) target + "RuntimeElements" else "runtimeElements"
                owner.exposeWebClassifier(runtime, classifier, nativeJar)
            }
        }
        for ((classifier, elements) in variants) {
            if (classifier in optional) {
                configureVariant(elements, Usage.JAVA_RUNTIME, desktop, if (desktop) requirements + runtime else upstream)
            } else publishNativeVariant(classifier, elements)
        }
        registerBindingBuilds(plan.tasks().filter { it.backend() == backend }, apiJar, jar, variants, projects, localJar)
        extensions.getByType<PublishingExtension>().publications.create<MavenPublication>(target) {
            groupId = publicationGroup
            artifactId = artifact
            from(component)
            artifact(sourcesJar(target) { dependsOn(generate); includeArchive(artifacts.get().sources(backend)) })
        }
    }
    fun cleanBindings(owner: Project, block: String, root: File) {
        val cleanSources = tasks.register<Delete>("${block}_clean_bindings") {
            description = "Removes the $block Java sources generated by jParser for $id."
            delete(provider { ModuleJavaSources.ownedFiles(id, root) })
        }
        tasks.named("clean") { dependsOn(cleanSources) }
        if (owner != builder) owner.tasks.named("clean") { dependsOn(cleanSources) }
    }
    cleanBindings(core, "api", coreJava)
    for ((backend, root) in adapterRoots) cleanBindings(binding.adapterModule(backend), backend.directory, root)

    // Publish the desktop runtime separately from the Java binding classes.
    nativeTasks[NativeVariant.SHARED.taskSuffix]?.let { build ->
        val name = "runtimeDesktop"
        val artifact = "$id-runtime-$platform"
        val runtime = tasks.register<Jar>("${name.taskSuffix()}_jar") {
            archiveBaseName.set(artifact)
            dependsOn(build)
            includeArchive(artifacts.get().desktopRuntime(build.get().destination.get().asFile))
        }
        val requires = plan.upstreamDependencies(artifact.removePrefix("$id-"))
        publishArtifact(name, artifact, runtime, requires)
    }

    val published = extensions.getByType<PublishingExtension>().publications.names
    fun stage(name: String, publications: List<String>) {
        val enabled = publications.filter { it in published }
        if (enabled.none { it !in listOf("api", "headers", "recipe") }) return
        tasks.register(name) {
            group = "publishing"
            dependsOn(enabled.map { "publish${it.replaceFirstChar(Char::uppercaseChar)}PublicationToStagingRepository" })
        }
    }
    for (backend in listOf(LibraryBackend.JNI, LibraryBackend.FFM)) {
        if (backend !in backends) continue
        val target = backend.directory
        val sdks = plan.requests().filter { backend in it.backends() && it.primary() && !it.mobile() }
        stage(target + "_stage", listOf("api", target) + sdks.map { "native${it.label()}" })
    }
    if (LibraryBackend.WEB in backends) stage("web_stage", listOf("api", "web", "headers"))
    if (LibraryBackend.CPP in backends) {
        stage("cpp_stage", listOf("api", "recipe", "cpp"))
        for (request in plan.requests()) {
            if (LibraryBackend.CPP !in request.backends() || !request.primary() || request.mobile()) continue
            val name = when (request.variant()) {
                NativeVariant.STATIC -> "cpp_stage_static"
                NativeVariant.SHARED -> "cpp_stage_shared"
                NativeVariant.WEB_STATIC -> "cpp_web_stage_static"
                NativeVariant.WEB_SHARED -> "cpp_web_stage_shared"
                else -> continue
            }
            stage(name, listOf("api", "recipe", "headers", "native${request.label()}"))
        }
    }
}
