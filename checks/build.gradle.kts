plugins { java }

// Compile the plain Java consumer against the staged SDK, isolated from Gradle and Playwright.
val sdk = sourceSets.create("sdk") {
    java.setSrcDirs(listOf("src/main/sdk", rootProject.file("examples/TestLib/lib/builder/src/main/java")))
}
val nativeRuntime = configurations.create("nativeRuntime") { isCanBeConsumed = false }
val jvmRuntime = configurations.create("jvmRuntime") { isCanBeConsumed = false }
val webRuntime = configurations.create("webRuntime") { isCanBeConsumed = false }

dependencies {
    implementation(libs.playwright)
    add(sdk.implementationConfigurationName, "com.github.xpenatan.jParser:gen-build-tool:${rootProject.version}")
    add(sdk.implementationConfigurationName, libs.jnative.core)
    nativeRuntime(libs.jnative.interop)
    jvmRuntime("com.github.xpenatan.jParser:jvm:${rootProject.version}")
    webRuntime(libs.teavm.jso)
    webRuntime("com.github.xpenatan.jParser:loader-web:${rootProject.version}")
    webRuntime(libs.teavm.jso.apis)
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(25)
    options.encoding = "UTF-8"
}
tasks.named<JavaCompile>(sdk.compileJavaTaskName) {
    dependsOn(":prepareSnapshot")
    source(rootProject.file("examples/TestLib/app/platform/desktop/cpp/src/main/java/demo/game/BuildTestLibApp.java"))
}
