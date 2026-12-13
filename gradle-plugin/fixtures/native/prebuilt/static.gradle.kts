jParser {
    val sdk = file("../../engine-sdk")
    val archive = if (hostPlatform.startsWith("windows")) "testlib_engine_static.lib" else "libtestlib_engine_static.a"
    prebuilt(hostPlatform, "static", sdk.resolve("lib/$archive"), sdk.resolve("include"))
}
