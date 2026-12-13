import com.github.xpenatan.jparser.api.NativePlatform
import com.github.xpenatan.jparser.gradle.bindingTarget

plugins {
    `java-library`
    id("com.github.xpenatan.jParser") apply false
}

java {
    sourceCompatibility = JavaVersion.VERSION_22
    targetCompatibility = JavaVersion.VERSION_22
}

val builder = parent!!.parent!!.project("builder")
val host = NativePlatform.current()
val nativeFile = System.mapLibraryName("testlib")
val sharedDir = if (host.startsWith("windows-")) "bin" else "lib"

val desktopJar = tasks.register<Jar>("desktopJar") {
    dependsOn("${builder.path}:buildNativeShared")
    archiveBaseName.set("testlib-ffm")
    archiveClassifier.set(host)

    manifest.attributes(NativePlatform.MANIFEST_PLATFORM to host)
    from(builder.layout.buildDirectory.file("jParser/shared/$sharedDir/$nativeFile"))
}

configurations.consumable("desktopNatives") {
    attributes.attribute(bindingTarget, host)
    outgoing.artifact(desktopJar)
}

tasks.assemble { dependsOn(desktopJar) }
