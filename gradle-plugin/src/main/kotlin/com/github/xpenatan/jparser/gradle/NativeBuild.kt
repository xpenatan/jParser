package com.github.xpenatan.jparser.gradle

import com.github.xpenatan.jparser.builder.NativeBuild as SdkBuild
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.*
import org.gradle.work.DisableCachingByDefault

@DisableCachingByDefault(because = "Native project outputs depend on the local checkout and SDK paths")
abstract class NativeProjectTask : DefaultTask() {
    @get:Input abstract val request: Property<SdkBuild>
    @get:Internal abstract val builderDirectory: DirectoryProperty
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val generated: DirectoryProperty
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val nativeProjects: ConfigurableFileCollection
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val prebuiltFiles: ConfigurableFileCollection
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val dependencySdks: ConfigurableFileCollection
    @get:Input abstract val hostPlatform: Property<String>
    @get:OutputDirectory abstract val destination: DirectoryProperty
}

@DisableCachingByDefault(because = "Generated CMake references the local checkout")
abstract class GenerateCMake : NativeProjectTask() {
    @TaskAction
    fun generateProject() {
        request.get().generateCMake(builderDirectory.get().asFile, generated.get().asFile, dependencySdks.files,
            destination.get().asFile)
    }
}

@DisableCachingByDefault(because = "The native toolchain and imported SDKs depend on the host")
abstract class NativeBuild : NativeProjectTask() {
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val cmakeProject: DirectoryProperty
    @get:LocalState abstract val workDirectory: DirectoryProperty

    @TaskAction
    fun buildNative() {
        request.get().compileProject(cmakeProject.get().asFile, generated.get().asFile,
            destination.get().asFile, workDirectory.get().asFile)
    }
}
