plugins { application }

val gameCore = project(path.substringBeforeLast(":platform:") + ":core")

dependencies {
    implementation(project(gameCore.path))
    implementation(project(":examples:SharedLib:libB:bindings:ffm"))
    implementation(project(":examples:SharedLib:libC:bindings:ffm"))
    implementation(project(":examples:SharedLib:libD:bindings:ffm"))
    implementation(project(":examples:SharedLib:libA:bindings:ffm"))
}

application {
    mainClass.set("demo.game.FfmMain")
    applicationDefaultJvmArgs = listOf("--enable-native-access=ALL-UNNAMED")
}
