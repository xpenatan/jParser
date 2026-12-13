package com.github.xpenatan.jparser.model;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import static com.github.xpenatan.jparser.model.Recipe.*;

/** Frame accessors use ordinary binding operations so every backend marshals the same values. */
final class CallbackOperations {
    static List<Operation> expand(LibraryDefinition library, List<Operation> declared) {
        var operations = new ArrayList<>(declared);
        var symbols = new HashSet<String>();
        declared.forEach(op -> symbols.add(op.symbol()));
        var callbacks = declared.stream().flatMap(op -> op.parameters().stream()).map(Param::callback)
                .filter(Objects::nonNull).distinct().toList();
        for (var callback : callbacks) {
            if (declared.stream().anyMatch(op -> op.owner().equals(callback.frame()))) {
                throw new IllegalArgumentException("Conflicting callback frame name " + callback.frame());
            }
            for (int i = 0; i < callback.parameters().size(); i++) {
                Param arg = callback.parameters().get(i);
                var reference = arg.reference();
                if (arg.type() == NativeType.REFERENCE && reference.passing() != null) {
                    reference = new Ref(reference.library(), reference.javaType(), reference.cppType());
                }
                operations.add(accessor(library, callback, "arg" + i, arg.type(), reference, List.of(), symbols));
            }
            if (callback.result() != NativeType.VOID) {
                operations.add(accessor(library, callback, "setResult", NativeType.VOID, null,
                        List.of(new Param("value", callback.result(), 0, callback.resultRef())), symbols));
            }
        }
        return List.copyOf(operations);
    }

    private static Operation accessor(LibraryDefinition lib, Callback callback, String name, NativeType result,
                                      Ref reference, List<Param> parameters, java.util.Set<String> symbols) {
        String symbol = "jp_" + lib.library().toLowerCase(Locale.ROOT) + "_v" + lib.abiMajor() + "_" + callback.frame() + "_" + name;
        if (!symbols.add(symbol)) throw new IllegalArgumentException("Duplicate callback export " + symbol);
        return new Operation(callback.frame(), name, name, Kind.STATIC, result, parameters, symbol, false,
                "<callback " + callback.name() + ">", 0, List.of(), false, false, reference);
    }

    private CallbackOperations() {}
}
