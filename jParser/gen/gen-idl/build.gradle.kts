plugins {
    `java-library`
    id("jparser-sdk")
}

dependencies {
    implementation(libs.gson)
    implementation(libs.javaparser)
}
