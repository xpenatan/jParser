pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
        google {
            content {
                includeGroupByRegex("com[.]android([.].*)?")
                includeGroupByRegex("androidx[.].*")
                includeGroupByRegex("com[.]google[.]testing[.].*")
            }
        }
    }
}

rootProject.name = "jParser"

dependencyResolutionManagement {
    repositories {
        maven {
            url = uri("build/snapshot-deploy")
            content { includeGroup("com.github.xpenatan.jParser") }
        }
        mavenCentral()
        google { content { includeGroupByRegex("com[.]android([.].*)?|androidx[.].*") } }
        maven("https://central.sonatype.com/repository/maven-snapshots/")
    }
}

include(":gradle-plugin")
include(":checks")

include(":jParser:api:api-core")
include(":jParser:loader:loader-core")
include(":jParser:loader:loader-web")
include(":jParser:runtime:core")

include(":jParser:gen:gen-idl")
include(":jParser:gen:gen-core")
include(":jParser:gen:gen-jni")
include(":jParser:gen:gen-ffm")
include(":jParser:gen:gen-web")
include(":jParser:gen:gen-jnative")
include(":jParser:gen:gen-build")
include(":jParser:gen:gen-build-tool")

include(":examples:tools:jnative")

include(":examples:TestLib:lib:base")
include(":examples:TestLib:lib:builder")
include(":examples:TestLib:lib:core")
include(":examples:TestLib:lib:bindings:jni")
include(":examples:TestLib:lib:bindings:ffm")
include(":examples:TestLib:lib:bindings:teavm")
include(":examples:TestLib:lib:bindings:cpp")

include(":examples:TestLib:app:core")
include(":examples:TestLib:app:platform:desktop:ffm")
include(":examples:TestLib:app:platform:desktop:cpp")
include(":examples:TestLib:app:platform:desktop:jni")
include(":examples:TestLib:app:platform:android:cpp")
include(":examples:TestLib:app:platform:android:jni")
include(":examples:TestLib:app:platform:ios:cpp")
include(":examples:TestLib:app:platform:web:cpp")
include(":examples:TestLib:app:platform:web:js")
include(":examples:TestLib:app:platform:web:wasm")

include(":examples:ManualLib:lib:base")
include(":examples:ManualLib:lib:builder")
include(":examples:ManualLib:lib:core")
include(":examples:ManualLib:lib:bindings:jni")
include(":examples:ManualLib:lib:bindings:ffm")
include(":examples:ManualLib:lib:bindings:teavm")
include(":examples:ManualLib:lib:bindings:cpp")

include(":examples:ManualLib:app:core")
include(":examples:ManualLib:app:platform:desktop:ffm")
include(":examples:ManualLib:app:platform:desktop:cpp")
include(":examples:ManualLib:app:platform:desktop:jni")
include(":examples:ManualLib:app:platform:android:cpp")
include(":examples:ManualLib:app:platform:android:jni")
include(":examples:ManualLib:app:platform:ios:cpp")
include(":examples:ManualLib:app:platform:web:cpp")
include(":examples:ManualLib:app:platform:web:js")
include(":examples:ManualLib:app:platform:web:wasm")

include(":examples:SharedLib:libA:base")
include(":examples:SharedLib:libA:builder")
include(":examples:SharedLib:libA:core")
include(":examples:SharedLib:libA:bindings:jni")
include(":examples:SharedLib:libA:bindings:ffm")
include(":examples:SharedLib:libA:bindings:teavm")
include(":examples:SharedLib:libA:bindings:cpp")

include(":examples:SharedLib:libB:base")
include(":examples:SharedLib:libB:builder")
include(":examples:SharedLib:libB:core")
include(":examples:SharedLib:libB:bindings:jni")
include(":examples:SharedLib:libB:bindings:ffm")
include(":examples:SharedLib:libB:bindings:teavm")
include(":examples:SharedLib:libB:bindings:cpp")

include(":examples:SharedLib:libC:base")
include(":examples:SharedLib:libC:builder")
include(":examples:SharedLib:libC:core")
include(":examples:SharedLib:libC:bindings:jni")
include(":examples:SharedLib:libC:bindings:ffm")
include(":examples:SharedLib:libC:bindings:teavm")
include(":examples:SharedLib:libC:bindings:cpp")

include(":examples:SharedLib:libD:base")
include(":examples:SharedLib:libD:builder")
include(":examples:SharedLib:libD:core")
include(":examples:SharedLib:libD:bindings:jni")
include(":examples:SharedLib:libD:bindings:ffm")
include(":examples:SharedLib:libD:bindings:teavm")
include(":examples:SharedLib:libD:bindings:cpp")

include(":examples:SharedLib:app:core")
include(":examples:SharedLib:app:platform:desktop:ffm")
include(":examples:SharedLib:app:platform:desktop:cpp")
include(":examples:SharedLib:app:platform:desktop:jni")
include(":examples:SharedLib:app:platform:android:cpp")
include(":examples:SharedLib:app:platform:android:jni")
include(":examples:SharedLib:app:platform:ios:cpp")
include(":examples:SharedLib:app:platform:web:cpp")
include(":examples:SharedLib:app:platform:web:js")
include(":examples:SharedLib:app:platform:web:wasm")
