package com.github.xpenatan.jparser.builder.cmake;

import com.github.xpenatan.jparser.generator.ByteTransfers;
import com.github.xpenatan.jparser.generator.ListenerSupport;
import com.github.xpenatan.jparser.generator.Sources;
import com.github.xpenatan.jparser.model.Recipe;
import com.google.gson.Gson;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

public final class EmscriptenToolchain {
    private EmscriptenToolchain() {}

    public static List<String> exports(Recipe model) {
        var exports = new ArrayList<String>();
        for (var op : model.operations()) if (Sources.mapped(op)) exports.add("_" + op.symbol());
        if (model.usesBytes()) ByteTransfers.symbols(model).forEach(symbol -> exports.add("_" + symbol));
        if (model.usesListeners()) ListenerSupport.symbols(model).forEach(symbol -> exports.add("_" + symbol));
        exports.add("_" + model.fingerprintSymbol());
        exports.add("_" + model.exceptionStatus().symbol());
        if (model.schema() >= 8) exports.add("_" + model.memoryOperation().symbol());
        return List.copyOf(exports);
    }

    public static Map<String, String> settings(Recipe model) {
        return settings(model, !model.webHost().isEmpty());
    }

    public static Map<String, String> settings(Recipe model, boolean side) {
        var settings = new LinkedHashMap<String, String>();
        settings.put("JP_WEB_SIDE", side ? "ON" : "OFF");
        settings.put("JP_WEB_EXPORTS", new Gson().toJson(exports(model)));
        return settings;
    }
}
