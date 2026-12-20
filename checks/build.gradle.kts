plugins { java }

val sdkRuntime = configurations.create("sdkRuntime") { isCanBeConsumed = false }
val nativeRuntime = configurations.create("nativeRuntime") { isCanBeConsumed = false }
val jvmRuntime = configurations.create("jvmRuntime") { isCanBeConsumed = false }
val webRuntime = configurations.create("webRuntime") { isCanBeConsumed = false }

dependencies {
    implementation(libs.playwright)
    sdkRuntime("com.github.xpenatan.jParser:gen-build-tool:${rootProject.version}")
    sdkRuntime(libs.jnative.core)
    nativeRuntime(libs.jnative.interop)
    nativeRuntime("com.github.xpenatan.jParser:api-core:${rootProject.version}")
    webRuntime("com.github.xpenatan.jParser:api-core:${rootProject.version}")
    jvmRuntime("com.github.xpenatan.jParser:jvm:${rootProject.version}")
    webRuntime(libs.teavm.jso)
    webRuntime("com.github.xpenatan.jParser:loader-web:${rootProject.version}")
    webRuntime(libs.teavm.jso.apis)
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(25)
    options.encoding = "UTF-8"
}
