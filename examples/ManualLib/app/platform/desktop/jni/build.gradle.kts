plugins { application }

val gameCore = project(path.substringBeforeLast(":platform:") + ":core")

dependencies {
    implementation(project(gameCore.path))
    implementation(project(":examples:ManualLib:lib:bindings:jni"))
}

application {
    mainClass.set("demo.game.JniMain")
    applicationDefaultJvmArgs = listOf("--enable-native-access=ALL-UNNAMED")
}
