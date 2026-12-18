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
            for (var method : callback.methods()) {
                String frame = callback.frame(method);
                if (declared.stream().anyMatch(op -> op.owner().equals(frame))) {
                    throw new IllegalArgumentException("Conflicting callback frame name " + frame);
                }
                for (int i = 0; i < method.parameters().size(); i++) {
                    Param arg = method.parameters().get(i);
                    var reference = arg.reference();
                    if (arg.type() == NativeType.REFERENCE && reference.passing() != null) {
                        reference = new Ref(reference.library(), reference.javaType(), reference.cppType());
                    }
                    operations.add(accessor(library, frame, "arg" + i, arg.type(), reference, List.of(), symbols));
                }
                if (method.result() != NativeType.VOID) {
                    operations.add(accessor(library, frame, "setResult", NativeType.VOID, null,
                            List.of(new Param("value", method.result(), 0, method.resultRef())), symbols));
                }
            }
        }
        return List.copyOf(operations);
    }

    private static Operation accessor(LibraryDefinition lib, String frame, String name, NativeType result,
                                      Ref reference, List<Param> parameters, java.util.Set<String> symbols) {
        String symbol = "jp_" + lib.library().toLowerCase(Locale.ROOT) + "_v" + lib.abiMajor() + "_" + frame + "_" + name;
        if (!symbols.add(symbol)) throw new IllegalArgumentException("Duplicate callback export " + symbol);
        return new Operation(frame, name, name, Kind.STATIC, result, parameters, symbol, false,
                "<callback " + frame + ">", 0, List.of(), false, false, reference);
    }

    private CallbackOperations() {}
}
