plugins {
    `java-library`
    id("jparser-sdk")
}

dependencies {
    api(project(":jParser:gen:gen-core"))
}

// The generator reads the module template. Games supply their own platform's loader classes.
sourceSets.main { resources.srcDir(project(":jParser:loader:loader-web").file("src/main/resources")) }
