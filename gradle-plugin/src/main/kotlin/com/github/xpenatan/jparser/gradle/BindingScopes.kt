package com.github.xpenatan.jparser.gradle

import com.github.xpenatan.jparser.builder.LibraryTargets
import com.github.xpenatan.jparser.builder.LibraryTargets.LinkOptions
import com.github.xpenatan.jparser.builder.NativeBuildOptions

/** Kotlin receivers for the SDK's Java Consumers. No platform or linkage defaults live here. */
@JParserDsl
open class DesktopScope<T : NativeBuildOptions> internal constructor(private val targets: LibraryTargets.Desktop<T>) {
    fun shared(configure: @JParserDsl T.() -> Unit) = targets.shared(configure)
    fun windows(configure: @JParserDsl T.() -> Unit = {}) = targets.windows(configure)
    fun linux(configure: @JParserDsl T.() -> Unit = {}) = targets.linux(configure)
    fun macos(configure: @JParserDsl T.() -> Unit = {}) = targets.macos(configure)
}

class JniScope internal constructor(private val targets: LibraryTargets.Jni) : DesktopScope<NativeBuildOptions>(targets) {
    fun android(configure: @JParserDsl NativeBuildOptions.() -> Unit = {}) = targets.android(configure)
}

class CppScope internal constructor(private val targets: LibraryTargets.Cpp) : DesktopScope<LinkOptions>(targets) {
    fun android(configure: @JParserDsl LinkOptions.() -> Unit = {}) = targets.android(configure)
    fun ios(configure: @JParserDsl LinkOptions.() -> Unit = {}) = targets.ios(configure)
    fun web(configure: @JParserDsl LinkOptions.() -> Unit = {}) = targets.web(configure)
}

@JParserDsl
class TeaVmScope internal constructor(private val targets: LibraryTargets.TeaVm) {
    fun shared(configure: @JParserDsl NativeBuildOptions.() -> Unit) = targets.shared(configure)
    fun js(configure: @JParserDsl NativeBuildOptions.() -> Unit = {}) = targets.js(configure)
    fun wasm(configure: @JParserDsl NativeBuildOptions.() -> Unit = {}) = targets.wasm(configure)
}
