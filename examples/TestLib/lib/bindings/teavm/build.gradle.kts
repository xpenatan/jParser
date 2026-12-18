import com.github.xpenatan.jparser.gradle.bindingArchives
import com.github.xpenatan.jparser.gradle.includeArchive

plugins {
    `java-library`
    id("com.github.xpenatan.jParser") apply false
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

bindingArchives { native ->
    tasks.register<Jar>("${native.name()}Jar") {
        archiveBaseName.set(native.artifact())
        archiveClassifier.set(native.classifier())
        includeArchive(native.archive())
    }
}
