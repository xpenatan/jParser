import com.github.xpenatan.jparser.api.NativePlatform
import com.github.xpenatan.jparser.gradle.bindingTarget

plugins {
    `java-library`
    id("com.github.xpenatan.jParser") apply false
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

val builder = parent!!.parent!!.project("builder")
val host = NativePlatform.current()
val nativeFile = System.mapLibraryName("corelib")
val sharedDir = if (host.startsWith("windows-")) "bin" else "lib"

val desktopJar = tasks.register<Jar>("desktopJar") {
    dependsOn("${builder.path}:buildNativeShared")
    archiveBaseName.set("corelib-jni")
    archiveClassifier.set(host)

    manifest.attributes(NativePlatform.MANIFEST_PLATFORM to host)
    from(builder.layout.buildDirectory.file("jParser/shared/$sharedDir/$nativeFile"))
}

configurations.consumable("desktopNatives") {
    attributes.attribute(bindingTarget, host)
    outgoing.artifact(desktopJar)
}

tasks.assemble { dependsOn(desktopJar) }
