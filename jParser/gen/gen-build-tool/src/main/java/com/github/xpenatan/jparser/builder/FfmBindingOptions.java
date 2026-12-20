package com.github.xpenatan.jparser.builder;

import com.github.xpenatan.jparser.model.*;
import com.github.xpenatan.jparser.model.Recipe.Operation;
import com.github.xpenatan.jparser.generator.Sources;
import java.util.*;
import java.util.function.Function;

/**
 * Shared FFM generation settings. All switches are off by default except symbol naming,
 * which inherits Builder.obfuscateBindings. No setting selects a build or changes compiler flags.
 */
public final class FfmBindingOptions {
    private boolean defaultCritical, accessors;
    boolean log, map, helper, utils;
    private Boolean obfuscate;
    private String salt = "";
    private Function<FfmMethod,CriticalMode> listener;
    private final Map<String, Set<String>> buffers = new LinkedHashMap<>(), strings = new LinkedHashMap<>();
    private final Map<String, Integer> returns = new LinkedHashMap<>();

    /** Only enable for an audited library of extremely short functions that cannot upcall. */
    public void defaultCritical(boolean enabled) { defaultCritical = enabled; }
    /** Opt generated field reads and writes into critical mode after auditing all native builds. */
    public void criticalAccessors(boolean enabled) { accessors = enabled; }
    /** Replaces the generation listener. INHERIT keeps the automatic decision. */
    public void criticalMethodListener(Function<FfmMethod,CriticalMode> value) { listener = Objects.requireNonNull(value); }
    public void clearCriticalMethodListener() { listener = null; }
    /** Log decisions during generation only. */
    public void logMethod(boolean enabled) { log = enabled; }
    public void downcallHelper(boolean enabled) { helper = enabled; }
    public void nativeUtils(boolean enabled) { utils = enabled; }
    public void obfuscateSymbols(boolean enabled) { obfuscate = enabled; }
    public void inheritSymbolNames() { obfuscate = null; }
    public void symbolSalt(String value) { salt = Objects.requireNonNull(value); }
    public void symbolMap(boolean enabled) { map = enabled; }
    /** Borrow the remaining direct buffer slice for one synchronous call. */
    public void directBuffer(String method, String parameter) { add(buffers, method, parameter); }
    public void removeDirectBuffer(String method, String parameter) { remove(buffers, method, parameter); }
    /** Borrow a null-terminated UTF-8 input for one call. */
    public void cStringInput(String method, String parameter) { add(strings, method, parameter); }
    public void removeCStringInput(String method, String parameter) { remove(strings, method, parameter); }
    /** Decode a borrowed native pointer. The positive bound includes the terminating NUL. */
    public void cStringReturn(String method, int maxBytes) {
        if (maxBytes <= 0) throw new IllegalArgumentException(method + " needs a positive C string bound");
        returns.put(method, maxBytes);
    }
    public void removeCStringReturn(String method) { returns.remove(method); }

    static void add(Map<String,Set<String>> map, String key, String param) {
        map.computeIfAbsent(key, ignored -> new LinkedHashSet<>()).add(param);
    }
    static void remove(Map<String,Set<String>> map, String key, String param) {
        var names = map.get(key);
        if (names != null && names.remove(param) && names.isEmpty()) map.remove(key);
    }

    Map<String,GenerationSettings.Call> resolve(Recipe recipe, Recipe original, GenerationSettings settings) {
        var calls = new TreeMap<String,GenerationSettings.Call>();
        var remaining = new TreeSet<>(buffers.keySet());
        remaining.addAll(strings.keySet());
        remaining.addAll(returns.keySet());
        var callbackOwners = new HashSet<String>();
        var exports = new HashSet<String>();
        for (var op : recipe.targetOperations()) {
            if (op.takesListener()) callbackOwners.add(op.owner());
            if (op.exportsSymbol()) exports.add(op.symbol());
        }
        exports.add(recipe.fingerprintSymbol());
        int handle = 0;
        for (int i = 0; i < recipe.operations().size(); i++) {
            Operation op = recipe.operations().get(i);
            if (op.block("FFM","REMOVE") != null || Sources.replacement(op,"FFM") != null) continue;
            var key = op.key();
            remaining.remove(key);
            var direct = buffers.getOrDefault(key, Set.of());
            var text = strings.getOrDefault(key, Set.of());
            int bound = returns.getOrDefault(key, 0);
            boolean transfer = !direct.isEmpty() || !text.isEmpty() || bound > 0;
            if (transfer) validateTransfer(settings, op, direct, text, bound);
            var plain = original.operations().get(i);
            String symbol = op.ffmSymbol();
            if (!op.external() && !op.definesFfmExport()) {
                if (Boolean.FALSE.equals(obfuscate)) symbol = plain.ffmSymbol();
                if (Boolean.TRUE.equals(obfuscate) || (obfuscate == null && recipe.obfuscateBindings() && !salt.isEmpty())) {
                    symbol = "jp_" + RecipeIO.digest(recipe.library()+"|ffm|"+salt+"|"+plain.symbol()+"|"+key).substring(0,20);
                }
                if (transfer) symbol = "jp_ffm_" + symbol;
            }
            if (!symbol.equals(op.symbol()) && !exports.add(symbol))
                throw new IllegalArgumentException("Duplicate FFM export " + symbol);
            boolean callback = callbackOwners.contains(op.owner()) || op.takesListener();
            boolean field = op.member() != null && switch (op.member().kind()) {
                case READ_FIELD, WRITE_FIELD -> true;
                default -> false;
            };
            String reason = recipe.helper(op.owner()) ? "native storage" : exclusion(op, callback);
            boolean critical = reason == null && (defaultCritical || accessors && field);
            String decision = reason != null ? reason : defaultCritical ? "defaultCritical"
                    : critical ? "accessor" : "default";
            if (listener != null) {
                var method = new FfmMethod(key, op.owner(), op.name(), op.hook(), symbol, "call" + handle,
                        op.javaResult(), op.parameters(), op.kind(), callback, field, op.source(), op.line());
                var mode = Objects.requireNonNull(listener.apply(method), "Missing critical decision for " + key);
                if (mode == CriticalMode.ENABLE && reason != null)
                    throw new IllegalArgumentException(key + " cannot be critical: " + reason);
                if (mode != CriticalMode.INHERIT) {
                    critical = mode == CriticalMode.ENABLE;
                    decision = "listener";
                }
            }
            handle++;
            boolean alternate = !symbol.equals(op.ffmSymbol());
            if (alternate || critical || transfer || log)
                calls.put(key, new GenerationSettings.Call(symbol, alternate, critical, direct, text, bound, log ? decision : null));
        }
        if (!remaining.isEmpty()) throw new IllegalArgumentException("Unknown FFM transfer method " + remaining);
        return calls;
    }

    private static String exclusion(Operation op, boolean callback) {
        if (callback) return "callback";
        if (!op.exposed() || op.kind() == Recipe.Kind.CREATE || op.kind() == Recipe.Kind.DESTROY) return "internal or lifecycle";
        if (op.compiledBody() != null || op.block("FFM","NATIVE") != null) return "custom native body";
        if (op.result().usesBytes() || op.parameters().stream().anyMatch(p -> p.type().usesBytes())) return "byte transfer";
        if (op.reference() != null && op.reference().byValue()) return "object allocation";
        if (op.status()) return "status check";
        return null;
    }

    private static void validateTransfer(GenerationSettings settings, Operation op, Set<String> direct, Set<String> text, int bound) {
        if (op.external() || op.compiledBody() != null || op.block("FFM","NATIVE") != null || op.takesListener()
                || op.status() || !op.exportsSymbol() || op.kind() == Recipe.Kind.DESTROY
                || bound > 0 && op.result() != NativeType.STRING)
            throw new IllegalArgumentException("Unsupported FFM transfer for " + op.key());
        for (var name : direct) {
            if (op.parameters().stream().noneMatch(p -> p.name().equals(name) && p.type() == NativeType.BUFFER
                    && (p.reference() == null || !p.reference().isArray())))
                throw new IllegalArgumentException(op.key() + " requires a ByteBuffer parameter " + name);
        }
        for (var name : text) {
            if (settings.ownedStrings().getOrDefault(op.key(), Set.of()).contains(name) || op.parameters().stream().noneMatch(p ->
                    p.name().equals(name) && p.type() == NativeType.STRING))
                throw new IllegalArgumentException(op.key() + " requires a borrowed String parameter " + name);
        }
    }
}
