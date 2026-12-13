plugins {
    `java-library`
    id("jparser-sdk")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    api(project(":jParser:gen:gen-core"))
    implementation(project(":jParser:api:api-core"))
    implementation(libs.gson)
}
