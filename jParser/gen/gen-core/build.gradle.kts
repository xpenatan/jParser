plugins {
    `java-library`
    id("jparser-sdk")
}

dependencies {
    api(project(":jParser:gen:gen-idl"))
    implementation(libs.javaparser)
}
