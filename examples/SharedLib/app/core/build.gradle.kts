plugins { `java-library` }

dependencies {
    compileOnlyApi("example.shared:writer-core:0.1.0")
    compileOnlyApi("example.shared:reader-core:0.1.0")
    compileOnlyApi("example.shared:label-core:0.1.0")
    compileOnly(libs.jnative.core)
}

tasks.compileJava {
    exclude("demo/game/BuildSharedLibApp.java")
}
