package com.github.xpenatan.jparser.builder;

import java.util.Locale;
import java.util.Map;

/** Native SDK variants supported by the Builder and the Gradle tasks. */
public enum NativeVariant {
    STATIC("Static", "static", "Release", "static"),
    SHARED("Shared", "shared", "Release", "shared"),
    STATIC_DEBUG("StaticDebug", "static", "Debug", "static-debug"),
    SHARED_DEBUG("SharedDebug", "shared", "Debug", "shared-debug"),
    WEB("Web", "web", "Release", "web"),
    WEB_JS("WebJs", "web", "Release", "web-js"),
    // The JS runtime links dependency archives without WebAssembly threads or native exceptions.
    WEB_JS_STATIC("WebJsStatic", "static", "Release", "web-js-static"),
    WEB_STATIC("WebStatic", "static", "Release", "web-static");

    private final String taskSuffix;
    private final String linkage;
    private final String configuration;
    private final String classifier;

    private NativeVariant(String taskSuffix, String linkage, String configuration, String classifier) {
        this.taskSuffix = taskSuffix;
        this.linkage = linkage;
        this.configuration = configuration;
        this.classifier = classifier;
    }

    /** Native module format loaded by the TeaVM application. */
    public static NativeVariant webRuntime(String format) {
        return switch (format) {
            case "js" -> WEB_JS;
            case "wasm" -> WEB;
            default -> throw new IllegalArgumentException("Expected js or wasm, got " + format);
        };
    }

    public String getTaskSuffix() {
        return taskSuffix;
    }

    public String getLinkage() {
        return linkage;
    }

    public String getConfiguration() {
        return configuration;
    }

    public String getClassifier() {
        return classifier;
    }

    public String getDirectoryName() {
        return this == WEB ? "web_wasm" : name().toLowerCase(Locale.ROOT);
    }
    public String getSourcePart() { return "native" + taskSuffix; }
    public boolean isWeb() { return this == WEB || this == WEB_JS || this == WEB_JS_STATIC || this == WEB_STATIC; }
    public String getComponent() { return component(Builder.hostPlatform()); }

    public String component(String platform) {
        return switch (this) {
            case WEB_STATIC -> "native-web-static";
            case WEB_JS, WEB_JS_STATIC -> "native-web-js-static";
            case WEB -> "headers";
            default -> "native-" + platform + "-" + classifier;
        };
    }

    public String sourcePart(String platform) {
        return "native" + taskSuffix(platform);
    }

    public String taskSuffix(String platform) {
        if (platform.equals("web")) return this == STATIC ? WEB_STATIC.taskSuffix : taskSuffix;
        StringBuilder prefix = new StringBuilder();
        if (!platform.equals(Builder.hostPlatform())) {
            for (var token : platform.split("[-_]")) {
                if (!token.isBlank()) prefix.append(Character.toUpperCase(token.charAt(0))).append(token.substring(1));
            }
        }
        return prefix + taskSuffix;
    }

    public static NativeVariant staticFor(String platform) {
        return platform.equals("web") ? WEB_STATIC : STATIC;
    }

    public NativeVariant select(String library, Map<String, String> overrides) {
        return overrides.containsKey(library) ? withLinkage(overrides.get(library)) : this;
    }

    public NativeVariant withLinkage(String linkage) {
        for (var variant : values()) {
            if (!variant.isWeb() && variant.linkage.equals(linkage) && variant.configuration.equals(configuration)) return variant;
        }
        throw new IllegalArgumentException("Unknown native linkage " + linkage);
    }

    public static NativeVariant forClassifier(String classifier) {
        for (var variant : values()) if (variant.classifier.equals(classifier)) return variant;
        throw new IllegalArgumentException("Unknown prebuilt variant " + classifier);
    }
}
