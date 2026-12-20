package com.github.xpenatan.jparser.model;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

/** The library builder's configuration. Source paths are relative to the builder project. */
public record LibraryDefinition(String library, String javaPackage, String facade, int abiMajor,
                                String header, String idl, String base, Map<String,String> symbols,
                                Map<String,String> nativeMethods, List<Recipe.Ref> imports,
                                List<Recipe.Dependency> dependencies, String webHost, boolean webMain, String cHeader,
                                Map<String,String> javaTypes, boolean obfuscateBindings, GenerationSettings settings) implements Serializable {
    public LibraryDefinition(String library, String javaPackage, String facade, int abiMajor, String header,
                             String idl, String base, Map<String,String> symbols, Map<String,String> nativeMethods,
                             List<Recipe.Ref> imports, List<Recipe.Dependency> dependencies, String webHost, boolean webMain,
                             String cHeader, Map<String,String> javaTypes, boolean obfuscateBindings) {
        this(library, javaPackage, facade, abiMajor, header, idl, base, symbols, nativeMethods, imports,
                dependencies, webHost, webMain, cHeader, javaTypes, obfuscateBindings, null);
    }

    public LibraryDefinition readable() {
        return new LibraryDefinition(library, javaPackage, facade, abiMajor, header, idl, base, symbols,
                nativeMethods, imports, dependencies, webHost, webMain, cHeader, javaTypes, false, settings);
    }

    public LibraryDefinition withSettings(GenerationSettings value) {
        return new LibraryDefinition(library, javaPackage, facade, abiMajor, header, idl, base, symbols,
                nativeMethods, imports, dependencies, webHost, webMain, cHeader, javaTypes, obfuscateBindings, value);
    }

    public LibraryDefinition(String library, String javaPackage, String facade, int abiMajor, String header,
                             String idl, String base, Map<String,String> symbols, Map<String,String> nativeMethods,
                             List<Recipe.Ref> imports, List<Recipe.Dependency> dependencies, String webHost, boolean webMain) {
        this(library, javaPackage, facade, abiMajor, header, idl, base, symbols, nativeMethods, imports,
                dependencies, webHost, webMain, header);
    }

    public LibraryDefinition(String library, String javaPackage, String facade, int abiMajor, String header,
                             String idl, String base, Map<String,String> symbols, Map<String,String> nativeMethods,
                             List<Recipe.Ref> imports, List<Recipe.Dependency> dependencies, String webHost, boolean webMain, String cHeader) {
        this(library, javaPackage, facade, abiMajor, header, idl, base, symbols, nativeMethods, imports,
                dependencies, webHost, webMain, cHeader, Map.of());
    }

    public LibraryDefinition(String library, String javaPackage, String facade, int abiMajor, String header,
                             String idl, String base, Map<String,String> symbols, Map<String,String> nativeMethods,
                             List<Recipe.Ref> imports, List<Recipe.Dependency> dependencies, String webHost, boolean webMain,
                             String cHeader, Map<String,String> javaTypes) {
        this(library, javaPackage, facade, abiMajor, header, idl, base, symbols, nativeMethods, imports,
                dependencies, webHost, webMain, cHeader, javaTypes, false);
    }

    public LibraryDefinition {
        javaTypes = Map.copyOf(javaTypes);
        symbols = Map.copyOf(symbols);
        nativeMethods = Map.copyOf(nativeMethods);
        imports = List.copyOf(imports);
        dependencies = List.copyOf(dependencies);
    }
}
