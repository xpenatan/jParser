package com.github.xpenatan.jparser.api;

import java.util.Locale;

/** Platform identifier used to locate native library resources. */
public final class NativePlatform {
    public static final String MANIFEST_PLATFORM = "JParser-Native-Platform";
    public static final String MANIFEST_PRELOAD_FOR = "JParser-Preload-For";
    public static final String MANIFEST_PRELOAD_FILE = "JParser-Preload-File";
    private NativePlatform() {
    }

    public static String current() {
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        String architecture = System.getProperty("os.arch").toLowerCase(Locale.ROOT);
        String machine = switch (architecture) {
            case "amd64", "x86_64" -> "x86_64";
            case "aarch64", "arm64" -> "aarch64";
            default -> architecture;
        };
        String system;
        if (os.startsWith("ios") || System.getProperty("moe.platform.name", "").toLowerCase(Locale.ROOT).startsWith("ios")) {
            system = "ios";
        } else if (System.getProperty("java.runtime.name", "").contains("Android")
                || "Dalvik".equals(System.getProperty("java.vm.name"))) {
            system = "android";
        } else {
            system = os.startsWith("windows") ? "windows" : os.startsWith("mac") ? "macos" : os;
        }
        return system + "-" + machine;
    }

}
