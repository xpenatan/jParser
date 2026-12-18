plugins {
    id("com.github.xpenatan.jParser.consumer")
    alias(libs.plugins.teavm)
}

val gameCore = project(path.substringBeforeLast(":platform:") + ":core")

jParser {
    webApplication(file("../../../core/src/main/resources"))
}

dependencies {
    implementation(project(gameCore.path))
    implementation("example.shared:writer-web:0.1.0")
    implementation("example.shared:reader-web:0.1.0")
    implementation("example.shared:label-web:0.1.0")
}

teavm {
    js {
        mainClass.set("demo.game.WebMain")
        targetFileName.set("application.js")
        entryPointName.set("launchApp")
    }
}

tasks.withType<Sync>().matching { it.name == "assembleWeb" }.configureEach {
    filesMatching("index.html") { expand("app" to "js") }
    from(tasks.named("generateJavaScript"))
}
