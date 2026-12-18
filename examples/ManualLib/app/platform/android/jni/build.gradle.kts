plugins { alias(libs.plugins.android.application) }

val gameCore = project(path.substringBeforeLast(":platform:") + ":core")
val abi = providers.gradleProperty("androidAbi").orElse("x86_64")
val bindingTarget = Attribute.of("com.github.xpenatan.jparser.target", String::class.java)

android {
    namespace = "demo.android"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.github.xpenatan.jparser.examples.manuallib"
        minSdk = 26
        targetSdk = 36
        ndk { abiFilters += abi.get() }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

configurations.configureEach {
    if (name.endsWith("RuntimeClasspath")) attributes.attributeProvider(bindingTarget, abi.map { "android-$it" })
}

dependencies {
    implementation(project(gameCore.path))
    implementation("example.manual:manual-jni:0.1.0")
}
