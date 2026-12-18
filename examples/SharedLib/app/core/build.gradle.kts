plugins { `java-library` }

val nativeBuilder = sourceSets.create("nativeBuilder") {
    java.setSrcDirs(listOf("src/main/jnative"))
}

dependencies {
    compileOnlyApi("example.shared:writer-core:0.1.0")
    compileOnlyApi("example.shared:reader-core:0.1.0")
    compileOnlyApi("example.shared:label-core:0.1.0")
    add(nativeBuilder.implementationConfigurationName, libs.jnative.core)
}
