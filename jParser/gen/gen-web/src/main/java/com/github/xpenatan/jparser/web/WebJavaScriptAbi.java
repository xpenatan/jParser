package com.github.xpenatan.jparser.web;

import com.github.xpenatan.jparser.generator.Sources;
import com.github.xpenatan.jparser.model.NativeType;
import com.github.xpenatan.jparser.model.Recipe;
import java.util.ArrayList;
import java.util.List;

/** Adapts wasm2js's low/high i32 ABI to the BigInt interface of the generated TeaVM binding. */
final class WebJavaScriptAbi {
    static String adapter(Recipe recipe) {
        var js = new StringBuilder("""
                function(module) {
                    const api = Object.create(module);
                    const low = value => Number(BigInt.asIntN(32, value));
                    const high = value => Number(BigInt.asIntN(32, value >> 32n));
                    const result = lo => (BigInt(module.getTempRet0() | 0) << 32n) | BigInt(lo >>> 0);
                """);
        for (var op : recipe.operations()) {
            if (Sources.mapped(op)) {
                wrap(js, op.symbol(), wide(op.wireResult()), op.wireParameters().stream().map(p -> wide(p.type())).toList());
            }
        }
        if (recipe.usesBytes()) {
            var prefix = recipe.bytesPrefix();
            wrap(js, prefix + "create", true, List.of(false));
            for (String name : List.of("data", "size", "free")) wrap(js, prefix + name, false, List.of(true));
        }
        if (recipe.usesListeners()) {
            var prefix = recipe.listenerPrefix();
            wrap(js, prefix + "create", true, List.of(false, true));
            wrap(js, prefix + "current", false, List.of(true));
            wrap(js, prefix + "release", true, List.of(true));
        }
        return js.append("    return api;\n}").toString();
    }

    private static boolean wide(NativeType type) {
        return type == NativeType.LONG || type == NativeType.HANDLE;
    }

    private static void wrap(StringBuilder js, String symbol, boolean wideResult, List<Boolean> wideArgs) {
        if (!wideResult && !wideArgs.contains(true)) return;
        var params = new ArrayList<String>();
        var args = new ArrayList<String>();
        for (int i = 0; i < wideArgs.size(); i++) {
            String name = "a" + i;
            params.add(name);
            if (wideArgs.get(i)) {
                args.add("low(" + name + ")");
                args.add("high(" + name + ")");
            } else args.add(name);
        }
        String call = "module._" + symbol + "(" + String.join(", ", args) + ")";
        js.append("    api._").append(symbol).append(" = (").append(String.join(", ", params))
                .append(") => ").append(wideResult ? "result(" + call + ")" : call).append(";\n");
    }

    private WebJavaScriptAbi() {}
}
