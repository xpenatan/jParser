plugins { application }

val gameCore = project(path.substringBeforeLast(":platform:") + ":core")

dependencies {
    implementation(project(gameCore.path))
    implementation(project(":examples:ManualLib:lib:bindings:ffm"))
}

application {
    mainClass.set("demo.game.FfmMain")
    applicationDefaultJvmArgs = listOf("--enable-native-access=ALL-UNNAMED")
}
