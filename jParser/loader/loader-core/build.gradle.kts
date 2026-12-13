plugins {
    `java-library`
    id("jparser-sdk")
}

dependencies {
    implementation(project(":jParser:api:api-core"))
}
