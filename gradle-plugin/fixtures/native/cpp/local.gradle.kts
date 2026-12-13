plugins { id("com.github.xpenatan.jParser.consumer") }

dependencies {
    implementation(project(":bindings:cpp"))
}

jparserGame {
    mainClass.set("demo.game.NativeBindingCheck")
}
