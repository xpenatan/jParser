plugins { application }

val gameCore = project(path.substringBeforeLast(":platform:") + ":core")

dependencies {
    implementation(project(gameCore.path))
    implementation(project(":examples:SharedLib:libB:bindings:jni"))
    implementation(project(":examples:SharedLib:libC:bindings:jni"))
    implementation(project(":examples:SharedLib:libD:bindings:jni"))
    implementation(project(":examples:SharedLib:libA:bindings:jni"))
}

application {
    mainClass.set("demo.game.JniMain")
    applicationDefaultJvmArgs = listOf("--enable-native-access=ALL-UNNAMED")
}
