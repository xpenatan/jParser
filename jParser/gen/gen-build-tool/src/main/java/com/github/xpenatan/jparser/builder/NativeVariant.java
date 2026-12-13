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
    public boolean isWeb() { return this == WEB || this == WEB_JS || this == WEB_STATIC; }
    public String getComponent() {
        return switch (this) {
            case WEB_STATIC, WEB_JS -> "native-web-static";
            case WEB -> "headers";
            default -> "native-" + Builder.hostPlatform() + "-" + classifier;
        };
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
