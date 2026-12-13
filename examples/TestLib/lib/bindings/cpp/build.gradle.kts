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
val nativeFile = System.mapLibraryName("testlib")
val sharedDir = if (host.startsWith("windows-")) "bin" else "lib"

val staticSdkJar = tasks.register<Jar>("staticSdkJar") {
    dependsOn("${builder.path}:buildNativeStatic")
    archiveBaseName.set("testlib-cpp")
    archiveClassifier.set("$host-static")
    from(builder.layout.buildDirectory.dir("jParser/static"))
}

val sharedSdkJar = tasks.register<Jar>("sharedSdkJar") {
    dependsOn("${builder.path}:buildNativeShared")
    archiveBaseName.set("testlib-cpp")
    archiveClassifier.set("$host-shared")
    manifest.attributes(NativePlatform.MANIFEST_PLATFORM to host)
    from(builder.layout.buildDirectory.file("jParser/shared/$sharedDir/$nativeFile"))
}

configurations.consumable("staticNatives") {
    attributes.attribute(bindingTarget, "$host-static")
    outgoing.artifact(staticSdkJar)
}

configurations.consumable("sharedNatives") {
    attributes.attribute(bindingTarget, "$host-shared")
    outgoing.artifact(sharedSdkJar)
}

tasks.assemble { dependsOn(staticSdkJar, sharedSdkJar) }
