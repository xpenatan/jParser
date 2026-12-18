plugins { `java-library` }

val nativeBuilder = sourceSets.create("nativeBuilder") {
    java.setSrcDirs(listOf("src/main/jnative"))
}

dependencies {
    compileOnlyApi("example.testlib:core:0.1.0")
    add(nativeBuilder.implementationConfigurationName, libs.jnative.core)
}
