plugins {
    `java-library`
    id("jparser-sdk")
}

base.archivesName.set("jvm")
extensions.configure<PublishingExtension> {
    publications.withType<MavenPublication>().configureEach { artifactId = "jvm" }
}

dependencies {
    implementation(project(":jParser:api:api-core"))
    implementation(project(":jParser:loader:loader-core"))
}
