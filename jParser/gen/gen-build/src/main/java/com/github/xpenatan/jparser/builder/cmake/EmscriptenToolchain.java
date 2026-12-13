package com.github.xpenatan.jparser.builder.cmake;

import com.github.xpenatan.jparser.generator.ByteTransfers;
import com.github.xpenatan.jparser.generator.ListenerSupport;
import com.github.xpenatan.jparser.generator.Sources;
import com.github.xpenatan.jparser.model.Recipe;
import com.google.gson.Gson;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

public record EmscriptenToolchain(List<String> arguments, Map<String, String> environment) {
    public List<String> getArguments() { return arguments; }
    public Map<String, String> getEnvironment() { return environment; }

    public static EmscriptenToolchain forLibrary(Recipe model, String platform) {
        var environment = environmentForBuild();
        var toolchain = new File(System.getenv("EMSDK"), "upstream/emscripten/cmake/Modules/Platform/Emscripten.cmake");
        var arguments = new ArrayList<>(List.of("-G", generator(platform), "-DCMAKE_TOOLCHAIN_FILE=" + toolchain));
        settings(model).forEach((key, value) -> arguments.add("-D" + key + "=" + value));
        return new EmscriptenToolchain(List.copyOf(arguments), environment);
    }

    public static String generator(String platform) {
        return platform.startsWith("windows") ? "MinGW Makefiles" : "Unix Makefiles";
    }

    public static Map<String, String> environmentForBuild() {
        String emsdk = System.getenv("EMSDK");
        if (emsdk == null || !new File(emsdk).isDirectory()) {
            throw new IllegalStateException("Building the web library requires an activated EMSDK");
        }
        var sdk = new File(emsdk);
        var tools = new File(sdk, "upstream/emscripten");
        var paths = new ArrayList<String>();
        File[] python = new File(sdk, "python").listFiles(File::isDirectory);
        if (python != null) Arrays.stream(python).max(Comparator.comparing(File::getName)).ifPresent(p -> paths.add(p.getAbsolutePath()));
        paths.add(tools.getAbsolutePath());
        if (System.getenv("PATH") != null) paths.add(System.getenv("PATH"));
        return Map.of("PATH", String.join(File.pathSeparator, paths), "EM_CONFIG", new File(sdk, ".emscripten").getAbsolutePath());
    }

    public static List<String> exports(Recipe model) {
        var exports = new ArrayList<String>();
        for (var op : model.operations()) if (Sources.mapped(op)) exports.add("_" + op.symbol());
        if (model.usesBytes()) ByteTransfers.symbols(model).forEach(symbol -> exports.add("_" + symbol));
        if (model.usesListeners()) ListenerSupport.symbols(model).forEach(symbol -> exports.add("_" + symbol));
        exports.add("_" + model.fingerprintSymbol());
        exports.add("_" + model.exceptionStatus().symbol());
        return List.copyOf(exports);
    }

    public static Map<String, String> settings(Recipe model) {
        var settings = new LinkedHashMap<String, String>();
        settings.put("JP_WEB_SIDE", model.webHost().isEmpty() ? "OFF" : "ON");
        settings.put("JP_WEB_MAIN", model.webMain() ? "ON" : "OFF");
        settings.put("JP_WEB_RUNTIME", "HEAP8,UTF8ToString,addFunction,removeFunction" + (model.webMain() ? ",loadDynamicLibrary" : ""));
        settings.put("JP_WEB_EXPORTS", new Gson().toJson(exports(model)));
        return settings;
    }
}
