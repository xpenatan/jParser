import org.apache.tools.ant.filters.ReplaceTokens

plugins {
    `kotlin-dsl`
    `maven-publish`
    id("jparser-sdk")
}

val browserCheck = sourceSets.create("browserCheck") { java.srcDir("fixtures/browser") }

tasks.named<JavaCompile>(browserCheck.compileJavaTaskName) {
    options.release.set(25)
}

dependencies {
    "browserCheckImplementation"(libs.playwright)
    implementation(project(":jParser:gen:gen-build-tool"))
    // Existing launcher build scripts use NativeLibraries.platform() from the plugin classpath.
    runtimeOnly(project(":jParser:runtime:core"))
}

tasks.register<JavaExec>("installChromium") {
    group = "verification"
    classpath = browserCheck.runtimeClasspath
    mainClass.set("com.microsoft.playwright.CLI")
    args("install", "chromium")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin.compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)

tasks.processResources {
    val metadata = mapOf("version" to project.version.toString(), "teavm" to libs.versions.teavm.get(), "jnative" to libs.versions.jnative.get())
    inputs.properties(metadata)
    filesMatching("**/version.properties") { filter<ReplaceTokens>("tokens" to metadata) }
}

apply(from = "gradle/checks.gradle.kts")
apply(from = "gradle/verification.gradle.kts")

for (name in listOf("verifyExamples", "verifyWebIdl", "verifyJParser2")) {
    val check = tasks.named(name)
    rootProject.tasks.register(name) {
        group = "verification"
        dependsOn(check)
    }
}
