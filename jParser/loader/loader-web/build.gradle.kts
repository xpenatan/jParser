plugins {
    `java-library`
    id("jparser-sdk")
}

dependencies {
    compileOnly(libs.teavm.core) { isTransitive = false }
    compileOnly(libs.teavm.jso)
    compileOnly(libs.teavm.jso.apis)
}

// Embed the same loader used by Builder.game in the binding for unmodified TeaVM launchers.
val embedLoader = tasks.register("embedLoader") {
    val script = layout.projectDirectory.file("src/main/resources/com/github/xpenatan/jparser/loader/web/module-loader.js.in")
    val output = layout.buildDirectory.dir("generated/loader")
    inputs.file(script)
    outputs.dir(output)
    doLast {
        val source = output.get().file("com/github/xpenatan/jparser/loader/LoaderScript.java").asFile
        source.parentFile.mkdirs()
        val js = script.asFile.readText().replace("\\", "\\\\")
        source.writeText("package com.github.xpenatan.jparser.loader;\nfinal class LoaderScript {\n" +
            "    static final String SOURCE = \"\"\"\n" + js + "\n\"\"\";\n}\n")
    }
}
sourceSets.main { java.srcDir(embedLoader) }
