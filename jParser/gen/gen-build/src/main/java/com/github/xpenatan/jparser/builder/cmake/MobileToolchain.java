package com.github.xpenatan.jparser.builder.cmake;

import java.io.File;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** Mobile CMake settings, resolved only when the corresponding project is requested. */
public final class MobileToolchain {
    public static final List<String> ANDROID = List.of("android-arm64-v8a", "android-x86_64", "android-armeabi-v7a", "android-x86");
    public static final List<String> IOS = List.of("ios-arm64", "ios-simulator-arm64", "ios-simulator-x86_64");

    private MobileToolchain() {}

    public static boolean mobile(String platform) {
        return platform.startsWith("android-") || platform.startsWith("ios-");
    }

    public static void validateTarget(String platform) {
        if (platform.startsWith("android-") && !ANDROID.contains(platform))
            throw new IllegalArgumentException("Unsupported Android target " + platform + ". Choose from " + ANDROID);
        if (platform.startsWith("ios-") && !IOS.contains(platform))
            throw new IllegalArgumentException("Unsupported iOS target " + platform + ". Choose from " + IOS);
    }

    public static String generator(String platform) {
        return platform.startsWith("android-") ? "Ninja" : "Unix Makefiles";
    }

    public static void configure(String platform, Map<String, String> settings) {
        validateTarget(platform);
        if (platform.startsWith("android-")) {
            String abi = platform.substring("android-".length());
            settings.put("CMAKE_TOOLCHAIN_FILE", CMakeImports.path(ndkToolchain()));
            settings.put("ANDROID_ABI", abi);
            settings.put("ANDROID_PLATFORM", "android-26");
            settings.put("ANDROID_STL", "c++_static");
            settings.put("CMAKE_ANDROID_ARCH_ABI", abi);
            boolean windows = File.separatorChar == '\\';
            var ninja = sdkFile("cmake", "bin/" + (windows ? "ninja.exe" : "ninja"));
            if (ninja != null) settings.put("CMAKE_MAKE_PROGRAM", CMakeImports.path(ninja));
        } else if (platform.startsWith("ios-")) {
            settings.put("CMAKE_SYSTEM_NAME", "iOS");
            settings.put("CMAKE_OSX_SYSROOT", platform.startsWith("ios-simulator-") ? "iphonesimulator" : "iphoneos");
            settings.put("CMAKE_OSX_ARCHITECTURES", platform.substring(platform.lastIndexOf('-') + 1));
            settings.put("CMAKE_OSX_DEPLOYMENT_TARGET", "15.0");
            settings.put("CMAKE_XCODE_ATTRIBUTE_CODE_SIGNING_ALLOWED", "NO");
        }
    }

    private static File ndkToolchain() {
        String file = "build/cmake/android.toolchain.cmake";
        for (var key : List.of("ANDROID_NDK_HOME", "ANDROID_NDK_ROOT", "ANDROID_NDK")) {
            String path = System.getenv(key);
            if (path == null || path.isBlank()) continue;
            var toolchain = new File(path, file);
            if (!toolchain.isFile()) throw new IllegalArgumentException(key + " has no " + file);
            return toolchain;
        }
        var installed = sdkFile("ndk", file);
        if (installed == null) throw new IllegalStateException("Android requires ANDROID_NDK_HOME or a side-by-side NDK in the Android SDK");
        return installed;
    }

    private static File sdkFile(String directory, String path) {
        for (var key : List.of("ANDROID_HOME", "ANDROID_SDK_ROOT")) {
            String home = System.getenv(key);
            if (home == null || home.isBlank()) continue;
            var versions = new File(home, directory).listFiles(File::isDirectory);
            if (versions == null) continue;
            var latest = Arrays.stream(versions).filter(v -> v.getName().matches("[0-9]+(\\.[0-9]+)*"))
                    .filter(v -> new File(v, path).isFile()).max((a,b) -> Arrays.compare(version(a), version(b)));
            if (latest.isPresent()) return new File(latest.get(), path);
        }
        return null;
    }

    private static int[] version(File value) {
        return Arrays.stream(value.getName().split("\\.")).mapToInt(Integer::parseInt).toArray();
    }
}
