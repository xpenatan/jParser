package com.github.xpenatan.jparser.idl.model;

import java.util.List;

public final class IdlParameter extends IdlNode {
    private final IdlType type;
    private final boolean optional;
    private final String defaultValue;

    public IdlParameter(String name, IdlSourceRange range, List<IdlExtendedAttribute> attributes, IdlType type, boolean optional) {
        this(name, range, attributes, type, optional, null);
    }

    public IdlParameter(String name, IdlSourceRange range, List<IdlExtendedAttribute> attributes, IdlType type, boolean optional, String defaultValue) {
        super(name, range, attributes);
        this.defaultValue = defaultValue;
        this.type = type;
        this.optional = optional;
    }

    public IdlType type() { return type; }
    public String defaultValue() { return defaultValue; }
    public boolean optional() { return optional; }
}
