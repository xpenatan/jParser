import com.github.xpenatan.jparser.verification.VerificationBuilds

plugins {
    base
    alias(libs.plugins.easyPublishing)
}

val publishedModules = listOf(
    ":gradle-plugin", ":jParser:api:api-core", ":jParser:runtime:core",
    ":jParser:loader:loader-core", ":jParser:loader:loader-web",
    ":jParser:gen:gen-idl", ":jParser:gen:gen-core", ":jParser:gen:gen-build",
    ":jParser:gen:gen-build-tool", ":jParser:gen:gen-jni", ":jParser:gen:gen-ffm",
    ":jParser:gen:gen-web", ":jParser:gen:gen-jnative"
)

val snapshot = providers.gradleProperty("jParserSnapshot").orElse(providers.exec {
    workingDir(rootDir)
    commandLine("git", "rev-parse", "HEAD")
}.standardOutput.asText.map { "${it.trim().take(7)}-SNAPSHOT" })
group = libs.versions.jParserGroup.get()
version = snapshot.get()

easyPublishing {
    modules(publishedModules)
    groupId.set(libs.versions.jParserGroup)
    releaseVersion.set(libs.versions.jParserRelease)
    snapshotVersion.set(snapshot)

    snapshotRepositoryUrl.set("https://central.sonatype.com/repository/maven-snapshots/")
    releaseRepositoryUrl.set("https://central.sonatype.com")
    username.set(providers.environmentVariable("CENTRAL_PORTAL_USERNAME").orElse(providers.environmentVariable("CENTRAL_USERNAME")))
    password.set(providers.environmentVariable("CENTRAL_PORTAL_PASSWORD").orElse(providers.environmentVariable("CENTRAL_PASSWORD")))
    signingKey.set(providers.environmentVariable("SIGNING_KEY"))
    signingPassword.set(providers.environmentVariable("SIGNING_PASSWORD"))

    pomName.set("jParser")
    pomDescription.set("Java bindings for native C and C++ libraries")
    projectUrl.set("https://github.com/xpenatan/jParser")
    developerId.set("Xpe")
    developerName.set("Natan")
    scmUrl.set(projectUrl)
    scmConnection.set("scm:git:https://github.com/xpenatan/jParser.git")
    scmDeveloperConnection.set("scm:git:ssh://git@github.com/xpenatan/jParser.git")
}

// Keep checkout verification out of the plugin's own build and published artifacts.
val pluginModule = project(":gradle-plugin")
pluginModule.pluginManager.withPlugin("jparser-sdk") {
    VerificationBuilds(pluginModule).registerChecks()
}

for (name in listOf(
    "verifyExamples", "verifyWebIdl", "verifyJParser2", "verifyDesktopExamples", "verifyBrowserExamples",
    "buildAndroidExamples", "verifyAndroidExamples", "buildIosExamples", "verifyIosExamples"
)) {
    tasks.register(name) {
        group = "verification"
        dependsOn(":gradle-plugin:$name")
    }
}
