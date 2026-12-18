plugins { `java-library` }

dependencies {
    compileOnlyApi("example.manual:core:0.1.0")
    compileOnly(libs.jnative.core)
}

tasks.compileJava {
    exclude("demo/game/BuildManualLibApp.java")
}
