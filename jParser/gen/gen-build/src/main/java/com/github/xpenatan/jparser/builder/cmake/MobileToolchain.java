package com.github.xpenatan.jparser.builder.cmake;

/** Classifies the explicitly declared mobile target names. */
public final class MobileToolchain {
    private MobileToolchain() {}

    public static boolean mobile(String platform) {
        return platform.startsWith("android-") || platform.startsWith("ios-");
    }
}
