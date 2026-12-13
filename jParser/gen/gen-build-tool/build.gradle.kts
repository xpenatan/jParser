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
    implementation(project(":jParser:gen:gen-build"))
    implementation(project(":jParser:gen:gen-jnative"))
    implementation(project(":jParser:gen:gen-jni"))
    implementation(project(":jParser:gen:gen-ffm"))
    implementation(project(":jParser:gen:gen-web"))
    testImplementation(libs.junit)
    testRuntimeOnly(libs.junit.launcher)
}

tasks.test { useJUnitPlatform() }
