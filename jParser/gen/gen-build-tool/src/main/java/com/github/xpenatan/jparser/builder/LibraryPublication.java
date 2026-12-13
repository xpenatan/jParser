package com.github.xpenatan.jparser.builder;

import com.github.xpenatan.jparser.model.Recipe;
import java.io.Serializable;
import java.util.List;

/** Maven identity written into the portable API. */
public record LibraryPublication(String group, String apiArtifact, String version) implements Serializable {
    public LibraryPublication {
        if (List.of(group, apiArtifact, version).stream().anyMatch(s -> s.isBlank() || s.contains(":"))) {
            throw new IllegalArgumentException("Expected Maven group, artifact and version, got " + group + ":" + apiArtifact + ":" + version);
        }
    }

    public String getGroup() { return group; }
    public String getApiArtifact() { return apiArtifact; }
    public String getVersion() { return version; }

    public LibraryReference reference(String library) {
        return new LibraryReference(library, group, version, library + "-recipe");
    }

    public String coordinate(String artifact) { return group + ":" + artifact + ":" + version; }

    public static String dependencyArtifact(Recipe.Dependency dependency, String component) {
        var parts = dependency.api().split(":");
        return parts[0] + ":" + dependency.library() + "-" + component + ":" + parts[2];
    }
}
