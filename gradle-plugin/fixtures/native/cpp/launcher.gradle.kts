plugins { id("com.github.xpenatan.jParser.consumer") }

dependencies {
    implementation(project(":core"))
    implementation(libs.jnative.interop)
}

jparserGame {
    sourceSet.set("main")
    mainClass.set("demo.game.NativeBindingCheck")
}
