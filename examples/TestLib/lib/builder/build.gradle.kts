import com.github.xpenatan.jparser.builder.NativeVariant

plugins {
    id("com.github.xpenatan.jParser")
}

val engineSdk = providers.gradleProperty("testlibEngine").map { file(it) }

jParser {
    mavenGroup.set("example.testlib")
    libName.set("testlib")
    facadeName.set("TestLib")
    idlFile.set(layout.projectDirectory.file("src/main/cpp/TestLib.idl"))
    javaType("NativeObjects", "SampleValue[]")
    packageName.set("demo.testlib")
    nativeHeader.set("testlib/TestLib.hpp")

    if (engineSdk.isPresent) {
        val sdk = engineSdk.get()
        val windows = hostPlatform.startsWith("windows")
        val archive = if (windows) "testlib_engine_static.lib" else "libtestlib_engine_static.a"
        val library = sdk.resolve(if (windows) "bin" else "lib").resolve(System.mapLibraryName("testlib_engine_shared"))
        val importLibrary = if (windows) sdk.resolve("lib/testlib_engine_shared.lib") else null
        prebuilt(hostPlatform, "static", sdk.resolve("lib/$archive"), sdk.resolve("include"))
        prebuilt(hostPlatform, "shared", library, sdk.resolve("include"), importLibrary)
    } else {
        cppSourcePath(file("src/main/cpp/source/TestLib"))
        nativeBuild {
            common {
                addCppSource(file("src/main/cpp/source/extensions"))
                cppInclude("src/**", "validation/**/*.cpp", "validation/**/*.cc")
                cppExclude("**/benchmarks/**")
                define("TESTLIB_ENABLE_VALIDATION", "1")
            }
            platform("web") {
                cppFlags("-Wall")
            }
            variant(NativeVariant.WEB) {
                linkerFlags("-sASSERTIONS=1")
            }
        }
    }
}

dependencies {
    implementation("com.github.xpenatan.jParser:gen-build-tool:${jParser.toolVersion}")
}

tasks.register<JavaExec>("buildWithSdk") {
    group = "jParser"
    description = "Runs TestLib's standalone Java Builder and assembles its static SDK."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("demo.testlib.build.BuildLib")
    workingDir(projectDir)
}
