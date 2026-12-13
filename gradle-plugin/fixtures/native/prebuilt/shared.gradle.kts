jParser {
    val sdk = file("../../engine-sdk")
    val windows = hostPlatform.startsWith("windows")
    val library = sdk.resolve(if (windows) "bin" else "lib").resolve(System.mapLibraryName("testlib_engine_shared"))
    val importLibrary = if (windows) sdk.resolve("lib/testlib_engine_shared.lib") else null
    prebuilt(hostPlatform, "shared", library, sdk.resolve("include"), importLibrary)
}
