import com.github.xpenatan.jparser.builder.tool.LibraryBackend

plugins {
    application
    id("com.github.xpenatan.jParser.consumer")
}

jParser {
    combinedBackend.set(LibraryBackend.JNI)
    nativeTarget.set(providers.gradleProperty("jniVariant").map { "$hostPlatform-$it" }.orElse(hostPlatform))
}

val gameCore = project(path.substringBeforeLast(":platform:") + ":core")

dependencies {
    implementation(project(gameCore.path))
    implementation("example.shared:writer-jni:0.1.0")
    implementation("example.shared:reader-jni:0.1.0")
    implementation("example.shared:label-jni:0.1.0")
    implementation("example.shared:corelib-jni:0.1.0")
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
