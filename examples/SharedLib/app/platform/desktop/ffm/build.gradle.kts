import com.github.xpenatan.jparser.builder.tool.LibraryBackend

plugins {
    application
    id("com.github.xpenatan.jParser.consumer")
}

jparserGame { combinedBackend.set(LibraryBackend.FFM) }

val gameCore = project(path.substringBeforeLast(":platform:") + ":core")

dependencies {
    implementation(project(gameCore.path))
    implementation("example.shared:writer-ffm:0.1.0")
    implementation("example.shared:reader-ffm:0.1.0")
    implementation("example.shared:label-ffm:0.1.0")
    implementation("example.shared:corelib-ffm:0.1.0")
}

application {
    mainClass.set("demo.game.FfmMain")
    applicationDefaultJvmArgs = listOf("--enable-native-access=ALL-UNNAMED")
}

tasks.register<JavaExec>("runCombined") {
    classpath = sourceSets.main.get().output + configurations["jparserCombinedRuntimeClasspath"]
    mainClass.set(application.mainClass)
    jvmArgs(application.applicationDefaultJvmArgs)
}
