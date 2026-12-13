plugins {
    `java-library`
    id("jparser-sdk")
}

dependencies {
    compileOnly(libs.teavm.jso)
}
