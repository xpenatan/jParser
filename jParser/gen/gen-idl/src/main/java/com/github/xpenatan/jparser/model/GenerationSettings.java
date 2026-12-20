package com.github.xpenatan.jparser.model;

import java.io.Serializable;
import java.util.*;

/** Immutable generation inputs. No closures or compiler settings cross the task boundary. */
public record GenerationSettings(Map<String, Call> calls, boolean logMethods, boolean symbolMap,
        boolean downcallHelper, boolean nativeUtils, boolean trace, Boolean finalClasses,
        Map<String, Boolean> finalOverrides, Map<String, String> packages, Set<String> ownership,
        Map<String, Set<String>> ownedStrings,
        Map<String, Set<String>> chars, Set<String> charResults, Map<String, String> methodNames) implements Serializable {
    public GenerationSettings {
        calls = sorted(calls);
        finalOverrides = sorted(finalOverrides);
        packages = sorted(packages);
        ownership = sorted(ownership);
        ownedStrings = parameters(ownedStrings);
        chars = parameters(chars);
        charResults = sorted(charResults);
        methodNames = methodNames == null ? Map.of() : sorted(methodNames);
    }

    private static <T> Map<String,T> sorted(Map<String,T> values) {
        return Collections.unmodifiableMap(new TreeMap<>(values));
    }

    private static Set<String> sorted(Set<String> values) {
        return Collections.unmodifiableSet(new TreeSet<>(values));
    }

    private static Map<String,Set<String>> parameters(Map<String,Set<String>> values) {
        var result = new TreeMap<String,Set<String>>();
        values.forEach((k,v) -> result.put(k, sorted(v)));
        return sorted(result);
    }

    public record Call(String symbol, boolean alternate, boolean critical, Set<String> direct, Set<String> strings,
                       int maxBytes, String decision) implements Serializable {
        public Call {
            Recipe.identifier(symbol, "FFM export");
            direct = sorted(direct);
            strings = sorted(strings);
        }
        public boolean transfer() { return !direct.isEmpty() || !strings.isEmpty() || maxBytes > 0; }
        public boolean address(String name) { return direct.contains(name) || strings.contains(name); }
    }

    public String fingerprint(String original) {
        var extra = new StringBuilder();
        calls.forEach((key, c) -> { if (c.alternate()) extra.append(key).append('|').append(c.symbol()).append('|')
                .append(c.direct()).append('|').append(c.strings()).append('|').append(c.maxBytes() > 0).append('\n'); });
        if (!ownedStrings.isEmpty()) extra.append(ownedStrings);
        return extra.isEmpty() ? original : RecipeIO.digest(original + "\n" + extra);
    }
}
