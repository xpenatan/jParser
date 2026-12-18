package com.github.xpenatan.jparser.gradle

import com.github.xpenatan.jparser.builder.Builder
import com.github.xpenatan.jparser.builder.LibraryArtifacts
import com.github.xpenatan.jparser.builder.tool.LibraryBackend
import com.github.xpenatan.jparser.builder.LibraryArchive
import com.github.xpenatan.jparser.builder.LibraryPublication
import com.github.xpenatan.jparser.builder.ModuleJavaSources
import com.github.xpenatan.jparser.builder.NativeVariant
import java.io.File
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.Task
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
import org.gradle.kotlin.dsl.findByType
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
    val reference = sdk.publication.reference(id).withWebMemory(library.webMain(), library.webHost())
    val publicationGroup = sdk.publication.group
    val apiArtifact = sdk.publication.apiArtifact
    val version = sdk.publication.version
    val platform = Builder.hostPlatform()
    val builder = project
    val core = binding.libraryModule(binding.moduleCoreSuffix.get())
    val coreJava = core.layout.projectDirectory.dir("src/main/java")
    val adapterRoots = selection.sources()
    tasks.register("describeBindings") {
        group = "jParser"
        description = "Show the SDK's selected targets, native inputs and classified outputs."
        val lines = plan.describe()
        doLast { lines.forEach { logger.lifecycle(it) } }
    }
    val generate = tasks.register<GenerateBindings>("generateBindings") {
        group = "jParser"
        request.set(selection)
        classifiers.set(plan.classifiers())
        for (backend in LibraryBackend.values()) {
            val module = binding.adapterModule(backend)
            archiveDirectories.put(backend, module.layout.buildDirectory.dir("libs").map { it.asFile.absolutePath })
        }
        library.idl()?.let { sources.from(builder.file(it)) }
        sources.from(builder.fileTree(library.base()) { include("**/*.java") })
        destination.set(layout.buildDirectory.dir("generated/jparser"))
    }
    val output = generate.flatMap { it.destination }
    val artifacts = generate.map { plan.artifacts(it.destination.get().asFile) }
    // Gradle queries source roots during dependency resolution, before generation runs.
    fun generatedSources(path: String) = generate.map { it.destination.get().dir(path) }
    core.pluginManager.apply("java-library")
    val api = core.extensions.getByType<JavaPluginExtension>().sourceSets.getByName("main")
    if (coreJava.asFile !in api.java.srcDirs) api.java.srcDir(coreJava)
    core.tasks.named(api.compileJavaTaskName) { dependsOn(generate) }
    core.tasks.named("javadoc") { dependsOn(generate) }
    api.resources.srcDir(generatedSources("api/resources"))
    for (module in (listOf(core, builder) + backends.map(binding::adapterModule)).distinct()) {
        module.extensions.add("jparserLibraryCoordinates", reference.marker() + ("builderPath" to builder.path))
    }
    val apiJar = core.tasks.named<Jar>("jar") { archiveBaseName.set(apiArtifact) }
    val nativeLoader = "com.github.xpenatan.jParser:loader-core:${binding.toolVersion}"
    val apiDependencies = listOf(nativeLoader) + library.dependencies().map { it.api() }
    apiDependencies.forEach { core.dependencies.add("api", it) }

    fun publishArtifact(name: String, artifactName: String, jar: TaskProvider<Jar>,
                        requires: List<String> = emptyList(), sources: TaskProvider<Jar>? = null) {
        val label = name.replaceFirstChar(Char::uppercaseChar)
        if (name == "recipe" || name.startsWith("native")) {
            tasks.register<Sync>("assembleJParserSource$label") {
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

    fun sourcesJar(part: String, contents: Jar.() -> Unit) = tasks.register<Jar>("${part}SourcesJar") {
        archiveBaseName.set("$id-$part")
        archiveClassifier.set("sources")
        contents()
    }

    publishArtifact("api", apiArtifact, apiJar, apiDependencies, sourcesJar("api") {
        dependsOn(generate)
        from(api.allSource)
    })
    val recipeJar = tasks.register<Jar>("recipeJar") {
        archiveBaseName.set(reference.recipeArtifact)
        dependsOn(generate)
        includeArchive(artifacts.get().recipe())
    }
    publishArtifact("recipe", reference.recipeArtifact, recipeJar)
    val headersJar = tasks.register<Jar>("headersJar") {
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
    for (nativeRequest in plan.requests()) {
        val native = nativeRequest.build()
        val variant = nativeRequest.variant()
        val label = nativeRequest.label()
        val mode = variant.linkage
        val component = nativeRequest.component()
        val requiredSdks = nativeRequest.dependencies()
        val classpath = configurations.create("jparser${label}Dependencies") { isCanBeConsumed = false }
        nativeRequest.prerequisites().forEach { dependencies.add(classpath.name, it) }
        fun NativeProjectTask.nativeInputs() {
            builderDirectory.set(layout.projectDirectory)
            generated.set(output)
            request.set(native)
            prebuiltFiles.from(native.prebuiltFiles(builder.projectDir))
            nativeProjects.from(native.sourceDirectories(builder.projectDir))
            dependencySdks.from(classpath)
            hostPlatform.set(platform)
        }
        val projectFiles = tasks.register<GenerateCMake>("generateCMake$label") {
            group = "jParser"
            description = "Writes the configured $label CMake project for $id."
            nativeInputs()
            destination.fileValue(nativeRequest.project())
        }
        val task = tasks.register<NativeBuild>("buildNative$label") {
            group = "jParser"
            description = "Builds the $label native SDK for $id."
            nativeInputs()
            cmakeProject.set(projectFiles.flatMap { it.destination })
            workDirectory.fileValue(nativeRequest.work())
            destination.fileValue(nativeRequest.install())
        }
        nativeTasks[label] = task
        if (mode != "web") {
            val artifact = "$id-$component"
            val jar = tasks.register<Jar>("native${label}Jar") {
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
        val sets = owner.extensions.getByType<JavaPluginExtension>().sourceSets
        val source = if (owner == builder) sets.create(target) else sets.getByName("main")
        val adapterRoot = adapterRoots.getValue(backend)
        if (adapterRoot !in source.java.srcDirs) source.java.srcDir(adapterRoot)
        owner.tasks.named<JavaCompile>(source.compileJavaTaskName) {
            dependsOn(generate)
            options.release.set(backend.javaRelease)
        }
        source.resources.srcDir(generatedSources("api/resources"))

        val upstream = library.dependencies().map { LibraryPublication.dependencyArtifact(it, target) }
        val loader = if (backend == LibraryBackend.WEB) "com.github.xpenatan.jParser:loader-web:${binding.toolVersion}" else nativeLoader
        val runtime = when (backend) {
            LibraryBackend.WEB -> listOf("org.teavm:teavm-jso:${binding.teaVmVersion}", "org.teavm:teavm-jso-apis:${binding.teaVmVersion}")
            LibraryBackend.CPP -> emptyList()
            else -> listOf("com.github.xpenatan.jParser:jvm:${binding.toolVersion}")
        }
        val requirements = listOf(loader) + upstream + if (backend == LibraryBackend.CPP) {
            listOf("com.github.xpenatan.jNative:jnative-interop:$defaultJNativeVersion")
        } else emptyList()
        val scope = if (owner == builder) source.implementationConfigurationName else "api"
        requirements.forEach { owner.dependencies.add(scope, it) }
        runtime.forEach { owner.dependencies.add(source.implementationConfigurationName, it) }

        val artifact = "$id-$target"
        val jar = if (owner == builder) tasks.register<Jar>("${target}Jar") { from(source.output) } else owner.tasks.named<Jar>("jar")
        jar.configure {
            archiveBaseName.set(artifact)
            if (backend == LibraryBackend.CPP) from(generatedSources("cpp/native")) { into("native") }
            if (backend == LibraryBackend.WEB) from(generatedSources("web/loaders")) { into("${LibraryArtifacts.WEB_ASSETS}/loaders") }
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
                if (includeBinding) attribute(TargetJvmVersion.TARGET_JVM_VERSION_ATTRIBUTE, backend.javaRelease)
            }
            if (includeBinding) elements.outgoing.artifact(jar)
            if (owner == builder) elements.outgoing.capability("$publicationGroup:$artifact:$version")
        }
        for ((name, usage) in listOf("api" to Usage.JAVA_API, "runtime" to Usage.JAVA_RUNTIME)) {
            val elements = if (owner == builder) {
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
        fun publishNativeVariant(elements: Configuration) {
            val desktop = backend == LibraryBackend.JNI || backend == LibraryBackend.FFM
            val sharedTarget = if (backend == LibraryBackend.CPP) "$platform-shared" else platform
            if ((desktop || backend == LibraryBackend.CPP) && elements.attributes.getAttribute(bindingTarget) == sharedTarget) {
                val imported = plan.requests().firstOrNull {
                    it.platform() == platform && it.variant() == NativeVariant.SHARED && backend in it.backends()
                }?.build()?.prebuilt.orEmpty()
                if (imported["kind"] == "shared") {
                    val binary = builder.file(imported.getValue("file"))
                    val dependency = tasks.register<Jar>("${target}PrebuiltJar") {
                        archiveBaseName.set(artifact)
                        archiveClassifier.set("$sharedTarget-prebuilt")
                        includeArchive(plan.artifacts().prebuiltRuntime(binary, platform))
                    }
                    elements.outgoing.artifact(dependency)
                    owner.tasks.named("assemble") { dependsOn(dependency) }
                }
            }
            configureVariant(elements, Usage.JAVA_RUNTIME, desktop, if (desktop) requirements + runtime else upstream)
            component.addVariantsFromConfiguration(elements) {
                mapToMavenScope("runtime")
                mapToOptional()
            }
        }
        if (owner != builder) evaluationDependsOn(owner.path)
        val archives = owner.extensions.findByType<BindingArchives>()
        val optional = mutableSetOf<String>()
        if (owner == builder || archives != null) {
            for (payload in plan.payloads(backend)) {
                val classifier = payload.classifier()
                val artifactJar = archives?.register?.invoke(payload) ?: tasks.register<Jar>(
                    target + payload.name().replaceFirstChar(Char::uppercaseChar) + "Jar"
                ) {
                    archiveBaseName.set(payload.artifact())
                    archiveClassifier.set(classifier)
                    includeArchive(payload.archive())
                }
                artifactJar.configure {
                    group = "build"
                    dependsOn(builder.tasks.named(payload.producerTask()))
                }
                val elements = if (owner == builder) "${target}Native-${classifier}Elements" else "${payload.name()}Natives"
                owner.configurations.consumable(elements) {
                    attributes.attribute(bindingTarget, classifier)
                    outgoing.artifact(artifactJar)
                }.get()
                if (payload.optional() && payload.platform() !in additionalTargets && classifier !in additionalTargets) {
                    optional += classifier
                } else owner.tasks.named("assemble") { dependsOn(artifactJar) }
            }
        }
        for (elements in owner.configurations.toList()) {
            val requestedTarget = elements.attributes.getAttribute(bindingTarget)
            if (elements.isCanBeConsumed && requestedTarget != null && requestedTarget != bindingsOnly &&
                (owner != builder || elements.name.startsWith("${target}Native-"))) {
                if (requestedTarget in optional) {
                    val desktop = backend == LibraryBackend.JNI || backend == LibraryBackend.FFM
                    configureVariant(elements, Usage.JAVA_RUNTIME, desktop, if (desktop) requirements + runtime else upstream)
                } else publishNativeVariant(elements)
            }
        }
        extensions.getByType<PublishingExtension>().publications.create<MavenPublication>(target) {
            groupId = publicationGroup
            artifactId = artifact
            from(component)
            artifact(sourcesJar(target) { dependsOn(generate); includeArchive(artifacts.get().sources(backend)) })
        }
    }
    val sourceOwners = listOf(core to coreJava.asFile) + adapterRoots.map { (backend, root) -> binding.adapterModule(backend) to root }
    for ((owner, roots) in sourceOwners.groupBy({ it.first }, { it.second })) {
        val cleanSources = owner.tasks.register<Delete>("cleanGeneratedBindings") {
            description = "Removes Java sources generated by jParser for $id in this module."
            delete(provider { roots.flatMap { ModuleJavaSources.ownedFiles(id, it) } })
        }
        owner.tasks.named("clean") { dependsOn(cleanSources) }
        if (owner != builder) tasks.named("clean") { dependsOn(cleanSources) }
    }

    // Keep the standalone, class-free desktop runtime coordinate for existing consumers.
    for (mode in listOf(NativeVariant.SHARED, NativeVariant.SHARED_DEBUG)) {
        val debug = mode == NativeVariant.SHARED_DEBUG
        val name = if (debug) "runtimeDesktopDebug" else "runtimeDesktop"
        val artifact = "$id-runtime-$platform" + if (debug) "-debug" else ""
        val build = nativeTasks[mode.taskSuffix] ?: continue
        val runtime = tasks.register<Jar>("${name}Jar") {
            archiveBaseName.set(artifact)
            dependsOn(build)
            includeArchive(artifacts.get().desktopRuntime(build.get().destination.get().asFile))
        }
        val requires = library.dependencies().map { LibraryPublication.dependencyArtifact(it, artifact.removePrefix("$id-")) }
        publishArtifact(name, artifact, runtime, requires)
    }
    core.tasks.named<JavaCompile>("compileJava") { options.release.set(LibraryArtifacts.API_RELEASE) }
    tasks.register<CheckBindings>("verifyBindingHeadings") {
        generated.set(output)
        adapterSources.set(adapterRoots)
        for (backend in backends) publishedSources.from(tasks.named<Jar>("${backend.directory}SourcesJar").flatMap { it.archiveFile })
    }

    val published = extensions.getByType<PublishingExtension>().publications.names
    val stages = mutableListOf<TaskProvider<Task>>()
    fun stage(name: String, publications: List<String>) {
        val enabled = publications.filter { it in published }
        if (enabled.none { it !in listOf("api", "headers", "recipe") }) return
        stages += tasks.register("stage$name") {
            group = "publishing"
            dependsOn(enabled.map { "publish${it.replaceFirstChar(Char::uppercaseChar)}PublicationToStagingRepository" })
        }
    }
    for (mode in listOf("Static", "Shared", "StaticDebug", "SharedDebug", "WebStatic")) {
        stage("Native$mode", listOf("api", "recipe", "headers", "native$mode"))
    }
    if (LibraryBackend.JNI in backends) stage("Jni", listOf("api", "jni", "runtimeDesktop", "nativeShared"))
    if (LibraryBackend.FFM in backends) stage("Ffm", listOf("api", "ffm", "runtimeDesktop", "nativeShared"))
    val webPublications = listOf("api", "web") + if (reference.sharedWebMemory()) listOf("nativeWebJsStatic") else emptyList()
    if ("wasm" in selection.webFormats()) stage("Web", webPublications + "headers")
    if ("js" in selection.webFormats()) stage("WebJs", webPublications)
    stage("TeaVm", webPublications)
    stage("Cpp", listOf("api", "recipe", "cpp"))
    val release = listOf("api", "recipe", "headers", "nativeStatic", "nativeShared")
    stage("NativeReleaseSdk", release)
    stage("NativeSdk", release + listOf("nativeStaticDebug", "nativeSharedDebug", "runtimeDesktopDebug"))
    tasks.register("stageLibrary") {
        group = "publishing"
        dependsOn(stages)
    }
}
