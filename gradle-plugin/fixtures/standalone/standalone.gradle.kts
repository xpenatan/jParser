plugins { java }

val sdkVersion = providers.gradleProperty("sdkVersion").get()
val nativeRuntime = configurations.create("nativeRuntime")
val compiler = configurations.create("compiler")
val jvmRuntime = configurations.create("jvmRuntime")
val webRuntime = configurations.create("webRuntime")

dependencies {
    implementation("com.github.xpenatan.jParser:gen-build-tool:$sdkVersion")
    nativeRuntime(libs.jnative.interop)
    compiler(libs.jnative.cli)
    jvmRuntime("com.github.xpenatan.jParser:jvm:$sdkVersion")
    webRuntime(libs.teavm.jso)
    webRuntime("com.github.xpenatan.jParser:loader-web:$sdkVersion")
    webRuntime(libs.teavm.jso.apis)
}

val buildLibrary = tasks.register<JavaExec>("buildLibrary") {
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("demo.testlib.build.BuildLib")
}
tasks.register<JavaExec>("runGame") {
    dependsOn(buildLibrary)
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("demo.game.StandaloneGame")
    doFirst { args(nativeRuntime.asPath, compiler.asPath) }
}

val checkAdapters = tasks.register<JavaExec>("checkAdapters") {
    dependsOn(buildLibrary)
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("demo.game.StandaloneAdapters")
    doFirst { args(jvmRuntime.asPath, webRuntime.asPath, nativeRuntime.asPath) }
}
tasks.register("checkBuilder") {
    dependsOn("runGame", checkAdapters)
    val sdkRuntime = configurations.runtimeClasspath.get().incoming.resolutionResult
    doLast {
        val kotlin = sdkRuntime.allComponents.mapNotNull { it.moduleVersion }.filter { it.group.startsWith("org.jetbrains.kotlin") }
        check(kotlin.isEmpty()) { "The Java Builder SDK pulled Kotlin onto the application runtime classpath: $kotlin" }
    }
}
