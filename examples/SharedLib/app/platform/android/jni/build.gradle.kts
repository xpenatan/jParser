plugins { alias(libs.plugins.android.application) }

val gameCore = project(path.substringBeforeLast(":platform:") + ":core")
val abi = providers.gradleProperty("androidAbi").getOrElse("x86_64")
require(abi in setOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")) { "Unknown Android ABI $abi" }
val bindingTarget = Attribute.of("com.github.xpenatan.jparser.target", String::class.java)
val jniTarget = providers.gradleProperty("jniVariant").map { if (it == "release") abi else "$abi-$it" }.getOrElse(abi)

android {
    namespace = "demo.android"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.github.xpenatan.jparser.examples.sharedlib"
        minSdk = 26
        targetSdk = 36
    }

    // Keep Android's incremental state and APK separate for each ABI and JNI build.
    flavorDimensions += "abi"
    productFlavors {
        create(jniTarget.replace('-', '_')) {
            dimension = "abi"
            ndk { abiFilters += abi }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

configurations.matching { it.name.endsWith("RuntimeClasspath") }.configureEach {
    attributes.attribute(bindingTarget, "android-$jniTarget")
}

dependencies {
    implementation(project(gameCore.path))
    implementation(project(":examples:SharedLib:libB:bindings:jni"))
    implementation(project(":examples:SharedLib:libC:bindings:jni"))
    implementation(project(":examples:SharedLib:libD:bindings:jni"))
    implementation(project(":examples:SharedLib:libA:bindings:jni"))
}
