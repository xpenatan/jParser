import com.github.xpenatan.jparser.builder.tool.LibraryBackend

plugins {
    application
    id("com.github.xpenatan.jParser.consumer")
}

jparserGame { combinedBackend.set(LibraryBackend.JNI) }

val gameCore = project(path.substringBeforeLast(":platform:") + ":core")

dependencies {
    implementation(project(gameCore.path))
    implementation("example.testlib:testlib-jni:0.1.0")
}

application {
    mainClass.set("demo.game.JniMain")
    applicationDefaultJvmArgs = listOf("--enable-native-access=ALL-UNNAMED")
}

tasks.register<JavaExec>("runCombined") {
    classpath = sourceSets.main.get().output + configurations["jparserCombinedRuntimeClasspath"]
    mainClass.set(application.mainClass)
    jvmArgs(application.applicationDefaultJvmArgs)
}
