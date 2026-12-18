plugins { alias(libs.plugins.android.application) }

val gameCore = project(path.substringBeforeLast(":platform:") + ":core")
val abi = providers.gradleProperty("androidAbi").getOrElse("x86_64")
require(abi in setOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")) { "Unknown Android ABI $abi" }
val bindingTarget = Attribute.of("com.github.xpenatan.jparser.target", String::class.java)

android {
    namespace = "demo.android"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.github.xpenatan.jparser.examples.sharedlib"
        minSdk = 26
        targetSdk = 36
    }

    // Give each ABI its own Android tasks, incremental state and APK.
    flavorDimensions += "abi"
    productFlavors {
        create(abi.replace('-', '_')) {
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
    attributes.attribute(bindingTarget, "android-$abi")
}

dependencies {
    implementation(project(gameCore.path))
    implementation("example.shared:writer-jni:0.1.0")
    implementation("example.shared:reader-jni:0.1.0")
    implementation("example.shared:label-jni:0.1.0")
    implementation("example.shared:corelib-jni:0.1.0")
}
