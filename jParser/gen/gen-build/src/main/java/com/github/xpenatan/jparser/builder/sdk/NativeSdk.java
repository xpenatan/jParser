package com.github.xpenatan.jparser.builder.sdk;

import java.io.File;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

public record NativeSdk(String name, File root, String abi, String linkage, String location,
                        String importLibrary, String generator, String configuration, String compiler,
                        String compilerVersion, String crt, Map<String, String> features) {

    public String getName() { return name; }
    public File getRoot() { return root; }
    public String getAbi() { return abi; }
    public String getLinkage() { return linkage; }
    public String getLocation() { return location; }
    public String getImportLibrary() { return importLibrary; }
    public String getGenerator() { return generator; }
    public String getConfiguration() { return configuration; }
    public String getCompiler() { return compiler; }
    public String getCompilerVersion() { return compilerVersion; }
    public String getCrt() { return crt; }
    public Map<String, String> getFeatures() { return features; }

    public String compilerMajor() {
        return compilerVersion.split("\\.", 2)[0];
    }

    public static void validateToolchains(List<NativeSdk> sdks, Map<String, String> requiredFeatures) {
        var identities = new HashSet<List<String>>();
        for (var sdk : sdks) {
            identities.add(List.of(sdk.compiler(), sdk.compilerMajor(), sdk.crt()));
        }
        if (identities.size() > 1) throw new IllegalArgumentException("Incompatible native compilers or CRTs: " + sdks);
        for (var feature : requiredFeatures.entrySet()) {
            var key = feature.getKey().split("\\.", 2);
            boolean found = key.length == 2 && sdks.stream().anyMatch(sdk -> sdk.name().equals(key[0])
                    && feature.getValue().equals(sdk.features().get("feature." + key[1])));
            if (!found) throw new IllegalArgumentException("Incompatible native SDK feature " + feature.getKey() + ": expected " + feature.getValue());
        }
    }
}
