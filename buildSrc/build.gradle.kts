import org.apache.tools.ant.filters.ReplaceTokens
import org.tomlj.Toml
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

buildscript {
    repositories { mavenCentral() }
    dependencies { classpath("org.tomlj:tomlj:1.1.1") }
}

plugins {
    `kotlin-dsl`
}

repositories { mavenCentral() }

// Compile the checkout's plugins for use by its own example projects.
val checkout = projectDir.parentFile
val catalog = Toml.parse(checkout.resolve("gradle/libs.versions.toml").toPath())
fun catalogLibrary(alias: String): String {
    val library = catalog.getTable("libraries.$alias")!!
    val version = catalog.getString("versions." + library.getString("version.ref"))
    return "${library.getString("module")}:$version"
}

sourceSets.main {
    java.srcDir(checkout.resolve("jParser/api/api-core/src/main/java"))
    java.srcDir(checkout.resolve("jParser/loader/loader-core/src/main/java"))
    java.srcDir(checkout.resolve("jParser/runtime/core/src/main/java"))
    java.srcDir(checkout.resolve("jParser/gen/gen-build/src/main/java"))
    java.srcDir(checkout.resolve("jParser/gen/gen-build-tool/src/main/java"))
    resources.srcDir(checkout.resolve("jParser/gen/gen-build/src/main/resources"))
    resources.srcDir(checkout.resolve("jParser/loader/loader-web/src/main/resources"))
    for (generator in listOf("idl", "core", "jni", "ffm", "web", "jnative")) {
        java.srcDir(checkout.resolve("jParser/gen/gen-$generator/src/main/java"))
        resources.srcDir(checkout.resolve("jParser/gen/gen-$generator/src/main/resources"))
    }
    resources.srcDir(checkout.resolve("gradle-plugin/src/main/resources"))
}

kotlin {
    sourceSets.main {
        kotlin.srcDir(checkout.resolve("gradle-plugin/src/main/kotlin"))
    }
    compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
}

gradlePlugin {
    plugins {
        register("jParserSdk") {
            id = "jparser-sdk"
            implementationClass = "com.github.xpenatan.jparser.JParserSdkPlugin"
        }
        register("jParser") {
            id = "com.github.xpenatan.jParser"
            implementationClass = "com.github.xpenatan.jparser.gradle.JParserPlugin"
        }
        register("jParserConsumer") {
            id = "com.github.xpenatan.jParser.consumer"
            implementationClass = "com.github.xpenatan.jparser.gradle.JParserConsumerPlugin"
        }
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    implementation(catalogLibrary("gson"))
    implementation(catalogLibrary("javaparser"))
}

val snapshot = providers.gradleProperty("jParserSnapshot").orElse(providers.exec {
    workingDir(checkout)
    commandLine("git", "rev-parse", "HEAD")
}.standardOutput.asText.map { it.trim().take(7) + "-SNAPSHOT" })

tasks.processResources {
    val metadata = mapOf("version" to snapshot.get(), "teavm" to catalog.getString("versions.teavm")!!, "jnative" to catalog.getString("versions.jnative")!!)
    inputs.properties(metadata)
    filesMatching("**/version.properties") { filter<ReplaceTokens>("tokens" to metadata) }
}
