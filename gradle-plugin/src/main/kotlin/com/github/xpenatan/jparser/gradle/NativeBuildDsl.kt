package com.github.xpenatan.jparser.gradle

import com.github.xpenatan.jparser.builder.NativeBuildOptions
import com.github.xpenatan.jparser.builder.NativeBuilds
import com.github.xpenatan.jparser.builder.NativeVariant

@DslMarker
@Target(AnnotationTarget.CLASS, AnnotationTarget.TYPE)
annotation class JParserDsl

@JParserDsl
class NativeBuildDsl internal constructor(private val builds: NativeBuilds) {
    fun common(configure: @JParserDsl NativeBuildOptions.() -> Unit) = builds.common(configure)
    fun platform(name: String, configure: @JParserDsl NativeBuildOptions.() -> Unit) = builds.platform(name, configure)
    fun variant(variant: NativeVariant, configure: @JParserDsl NativeBuildOptions.() -> Unit) = builds.variant(variant, configure)
    fun platform(name: String, variant: NativeVariant, configure: @JParserDsl NativeBuildOptions.() -> Unit) =
        builds.platform(name, variant, configure)
}
