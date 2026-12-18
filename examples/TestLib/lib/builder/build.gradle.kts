plugins {
    id("com.github.xpenatan.jParser")
}

jParser {
    shared {
        mavenGroup.set("example.testlib")
        libName.set("testlib")
        packageName.set("demo.testlib")
        facadeName.set("TestLib")
        idlFile.set(file("src/main/cpp/TestLib.idl"))
        nativeHeader.set("testlib/TestLib.hpp")
        prebuiltSdk(providers.gradleProperty("testlibEngine"), "testlib_engine")

        cppStandard(20)
        cppSourcePath("src/main/cpp/source/TestLib")
        addCppSource("src/main/cpp/source/extensions")
        cppInclude("src/**", "validation/**/*.cpp", "validation/**/*.cc")
        cppExclude("**/benchmarks/**")
        define("TESTLIB_ENABLE_VALIDATION", "1")
    }

    jni {
        windows {}
        linux {}
        macos {}
        android {}
    }

    jni("debug") {
        cmake("-DCMAKE_BUILD_TYPE=Debug")
        windows {}
        linux {}
        macos {}
        android {}
    }

    jni("release") {
        cmake("-DCMAKE_BUILD_TYPE=Release")
        windows {}
        linux {}
        macos {}
        android {}
    }

    ffm {
        windows {}
        linux {}
        macos {}
    }

    cpp {
        shared {
            staticLibrary()
            sharedLibrary()
        }

        windows {}
        linux {}
        macos {}

        android { staticLibrary() }
        ios { staticLibrary() }
        web {
            staticLibrary()
            cppFlags("-Wall")
        }
    }

    web {
        cppFlags("-Wall")
        linkerFlags("-sASSERTIONS=1")
    }
}

dependencies {
    implementation("com.github.xpenatan.jParser:gen-build-tool:${jParser.toolVersion}")
}

tasks.register<JavaExec>("shared_build_with_sdk") {
    group = "jParser"
    description = "Runs TestLib's standalone Java Builder and assembles its static SDK."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("demo.testlib.build.BuildLib")
    workingDir(projectDir)
    args(providers.gradleProperty("testlibEngine").map { listOf(it) }.orElse(emptyList()).get())
}
