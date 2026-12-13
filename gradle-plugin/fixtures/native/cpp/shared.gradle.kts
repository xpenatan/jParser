plugins { id("com.github.xpenatan.jParser.consumer") }

val allStatic = providers.gradleProperty("allStatic").isPresent

if (allStatic) {
    tasks.named<com.github.xpenatan.jparser.gradle.GenerateGameBindings>("generateJNativeBindings") {
        doFirst {
            val names = recipes.files.map { it.name }.toSet()
            val target = jparserGame.hostPlatform
            check(names == setOf("corelib", "writer", "reader", "label").map { "$it-cpp-0.1.0-$target-static.jar" }.toSet()) {
                "Expected the four static classifiers as binding inputs, got $names"
            }
        }
    }
}

dependencies {
    implementation(project(":core"))
    implementation("example.shared:writer-cpp:0.1.0")
    implementation("example.shared:reader-cpp:0.1.0")
    implementation("example.shared:label-cpp:0.1.0")
}

jparserGame {
    sourceSet.set("main")
    mainClass.set("demo.game.NativeBindingCheck")
    if (!allStatic) libraryLinkage.put("label", "shared")
    val os = System.getProperty("os.name").lowercase()
    val map = when {
        os.startsWith("windows") -> "/MAP"
        os.startsWith("mac") -> "-Wl,-map,shared-game.map"
        else -> "-Wl,-Map=shared-game.map"
    }
    cmakeArguments.add("-DCMAKE_EXE_LINKER_FLAGS=$map")
}
