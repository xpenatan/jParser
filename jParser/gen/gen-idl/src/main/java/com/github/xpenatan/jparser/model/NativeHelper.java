package com.github.xpenatan.jparser.model;

import java.util.*;
import java.util.regex.Pattern;
import static com.github.xpenatan.jparser.model.Recipe.*;
import static com.github.xpenatan.jparser.model.NativeType.*;

/** The same shape drives the Java API and the SDK's native storage declarations. */
public record NativeHelper(String name, NativeType type, int width, boolean array) {
    private static final Pattern NAME = Pattern.compile("Native(Bool|Byte|Int|Long|Float|Double|String)(Array|[234])?");

    public static NativeHelper parse(String name) {
        var matcher = NAME.matcher(name);
        if (matcher.matches()) {
            var type = NativeType.valueOf(matcher.group(1).toUpperCase(Locale.ROOT));
            var suffix = matcher.group(2);
            if (suffix == null) return new NativeHelper(name, type, 1, false);
            if (type != STRING && suffix.equals("Array")) return new NativeHelper(name, type, 1, true);
            if (type != STRING && type != BYTE && type != BOOL)
                return new NativeHelper(name, type, Integer.parseInt(suffix), false);
        }
        throw new IllegalArgumentException("Unknown native helper " + name);
    }

    public String component(int i) { return width == 1 ? (type == STRING ? "value" : "get") : "xyzw".substring(i, i+1); }

    void declare(List<BindingDeclaration> methods) {
        var args = new ArrayList<Param>();
        if (array) args.add(new Param("size", INT));
        else for (int i = 0; i < width; i++) args.add(new Param(component(i), type));
        methods.add(new BindingDeclaration(name, "create", Kind.CREATE, VOID, List.copyOf(args), "<helper>", 1, null, false));
        methods.add(new BindingDeclaration(name, "destroy", Kind.DESTROY, VOID, List.of(), "<helper>", 1, null, false));
        if (array) {
            method(methods, "size", INT);
            method(methods, "resize", VOID, new Param("length", INT));
            method(methods, "get", type, new Param("index", INT));
            method(methods, "set", VOID, new Param("index", INT), new Param("value", type));
        } else {
            for (int i = 0; i < width; i++) method(methods, component(i), type);
            method(methods, "set", VOID, args.toArray(Param[]::new));
        }
    }

    private void method(List<BindingDeclaration> methods, String method, NativeType result, Param... args) {
        methods.add(new BindingDeclaration(name, method, Kind.INSTANCE, result, List.of(args), "<helper>", 1, null, false));
    }
}
