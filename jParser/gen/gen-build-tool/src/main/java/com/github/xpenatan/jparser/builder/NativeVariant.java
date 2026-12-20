package com.github.xpenatan.jparser.builder;

import java.util.Locale;
import java.util.Map;

/** Native SDK variants supported by the Builder and the Gradle tasks. */
public enum NativeVariant {
    STATIC("Static", "static", "static"),
    SHARED("Shared", "shared", "shared"),
    WEB("Web", "web", "web"),
    WEB_SHARED("WebShared", "shared", "web-shared"),
    WEB_STATIC("WebStatic", "static", "web-static");

    private final String taskSuffix;
    private final String linkage;
    private final String classifier;

    private NativeVariant(String taskSuffix, String linkage, String classifier) {
        this.taskSuffix = taskSuffix;
        this.linkage = linkage;
        this.classifier = classifier;
    }

    public String getTaskSuffix() {
        return taskSuffix;
    }

    public String getLinkage() {
        return linkage;
    }

    public String getClassifier() {
        return classifier;
    }

    public String getDirectoryName() {
        return this == WEB ? "web_wasm" : name().toLowerCase(Locale.ROOT);
    }
    public String getSourcePart() { return "native" + taskSuffix; }
    public boolean isWeb() { return this == WEB || isWebSdk(); }
    public boolean isWebSdk() { return this == WEB_STATIC || this == WEB_SHARED; }
    public String getComponent() { return component(Builder.hostPlatform()); }

    public String component(String platform) {
        return switch (this) {
            case WEB_STATIC, WEB_SHARED -> "native-" + classifier;
            case WEB -> "headers";
            default -> "native-" + platform + "-" + classifier;
        };
    }

    public String sourcePart(String platform) {
        return "native" + taskSuffix(platform);
    }

    public String taskSuffix(String platform) {
        if (platform.equals("web")) return switch (this) {
            case STATIC -> WEB_STATIC.taskSuffix;
            case SHARED -> WEB_SHARED.taskSuffix;
            default -> taskSuffix;
        };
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
            if (variant != WEB && isWeb() == variant.isWeb() && variant.linkage.equals(linkage)) return variant;
        }
        throw new IllegalArgumentException("Unknown native linkage " + linkage);
    }

    public static NativeVariant forClassifier(String classifier) {
        for (var variant : values()) if (variant.classifier.equals(classifier)) return variant;
        throw new IllegalArgumentException("Unknown prebuilt variant " + classifier);
    }
}
