import com.github.xpenatan.jparser.builder.NativeVariant

plugins {
    id("com.github.xpenatan.jParser")
}

jParser {
    mavenGroup.set("example.testlib")
    libName.set("testlib")
    facadeName.set("TestLib")
    idlFile.set(layout.projectDirectory.file("src/main/cpp/TestLib.idl"))
    javaType("NativeObjects", "SampleValue[]")
    cppSourcePath(file("src/main/cpp/source/TestLib"))
    packageName.set("demo.testlib")
    nativeHeader.set("testlib/TestLib.hpp")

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
