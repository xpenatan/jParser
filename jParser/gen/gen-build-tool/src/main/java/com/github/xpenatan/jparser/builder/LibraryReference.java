package com.github.xpenatan.jparser.builder;

import java.util.Map;

/** Companion artifacts a dependency manager can resolve for a published Java API. */
public record LibraryReference(String library, String group, String version, String recipeArtifact, boolean sharedWebMemory) {
    public LibraryReference(String library, String group, String version, String recipeArtifact) {
        this(library, group, version, recipeArtifact, false);
    }

    public LibraryReference withWebMemory(boolean main, String host) {
        return new LibraryReference(library, group, version, recipeArtifact, main || (host != null && !host.isBlank()));
    }

    public String getLibrary() { return library; }
    public String getGroup() { return group; }
    public String getVersion() { return version; }
    public String getRecipeArtifact() { return recipeArtifact; }

    public String getRecipeCoordinate() { return group + ":" + recipeArtifact + ":" + version; }

    public String sdkCoordinate(NativeVariant variant) {
        return group + ":" + library + "-" + variant.getComponent() + ":" + version;
    }

    public String sdkCoordinate(NativeVariant variant, String platform) {
        return group + ":" + library + "-" + variant.component(platform) + ":" + version;
    }

    public Map<String, String> marker() {
        return Map.of("library", library, "group", group, "version", version, "recipe", recipeArtifact,
                "sharedWebMemory", Boolean.toString(sharedWebMemory));
    }

    public static LibraryReference fromMarker(Map<?, ?> marker) {
        return new LibraryReference(field(marker, "library"), field(marker, "group"), field(marker, "version"), field(marker, "recipe"),
                Boolean.parseBoolean(String.valueOf(marker.get("sharedWebMemory"))));
    }

    private static String field(Map<?, ?> marker, String key) {
        if (marker.get(key) instanceof String value) return value;
        throw new IllegalArgumentException("Missing " + key + " in jParser library marker");
    }
}
