package com.github.xpenatan.jparser.gradle

import com.github.xpenatan.jparser.builder.LibraryTargets
import com.github.xpenatan.jparser.builder.NativeBuildOptions

/** Kotlin receivers for the SDK's Java Consumers. No platform or linkage defaults live here. */
@JParserDsl
open class DesktopScope<T : NativeBuildOptions> internal constructor(private val targets: LibraryTargets.Desktop<T>) {
    fun primaryArtifact() = targets.primaryArtifact()
    fun generateTask(enabled: Boolean) = targets.generateTask(enabled)
    fun shared(configure: @JParserDsl T.() -> Unit) = targets.shared(configure)
    fun clearCmake() = targets.clearCmake()
    fun cmake(vararg arguments: String) = targets.cmake(*arguments)
    fun windows(configure: @JParserDsl T.() -> Unit = {}) = targets.windows(configure)
    fun linux(configure: @JParserDsl T.() -> Unit = {}) = targets.linux(configure)
    fun macos(configure: @JParserDsl T.() -> Unit = {}) = targets.macos(configure)
}

class JniScope internal constructor(private val targets: LibraryTargets.Jni) : DesktopScope<NativeBuildOptions>(targets) {
    fun android(configure: @JParserDsl NativeBuildOptions.() -> Unit = {}) = targets.android(configure)
}

class CppScope internal constructor(private val targets: LibraryTargets.Cpp) : DesktopScope<NativeBuildOptions>(targets) {
    fun android(configure: @JParserDsl NativeBuildOptions.() -> Unit = {}) = targets.android(configure)
    fun ios(configure: @JParserDsl NativeBuildOptions.() -> Unit = {}) = targets.ios(configure)
    fun web(configure: @JParserDsl NativeBuildOptions.() -> Unit = {}) = targets.web(configure)
}
