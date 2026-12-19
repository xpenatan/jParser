import org.apache.tools.ant.filters.ReplaceTokens

plugins {
    `kotlin-dsl`
    `maven-publish`
    id("jparser-sdk")
}

gradlePlugin {
    plugins {
        register("jParser") {
            id = "com.github.xpenatan.jParser"
            implementationClass = "com.github.xpenatan.jparser.gradle.JParserPlugin"
        }
    }
}

dependencies {
    implementation(project(":jParser:gen:gen-build-tool"))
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
