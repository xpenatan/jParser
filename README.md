# jParser 2.0

This branch is the starting point for the jParser redesign. The Gradle build currently contains only the root project. The [1.x implementation and examples](https://github.com/xpenatan/jParser/tree/master) are available on `master`.

## Build

From a Git checkout, run the Gradle wrapper. The build is checked with JDK 25.

| Task | Windows | macOS or Linux |
|---|---|---|
| Build the root project | `.\gradlew.bat build` | `./gradlew build` |
| Print the snapshot version | `.\gradlew.bat -q snapshotVersion` | `./gradlew -q snapshotVersion` |

The snapshot version uses the first seven characters of the current Git commit followed by `-SNAPSHOT`. The `jParserSnapshot` Gradle property can supply the version explicitly, including in a source archive without Git metadata. Maven publication resumes when the first 2.0 modules are ready.
