package com.github.xpenatan.jparser.idl.model;

import java.util.List;

public final class IdlParameter extends IdlNode {
    private final IdlType type;
    private final boolean optional;

    public IdlParameter(String name, IdlSourceRange range, List<IdlExtendedAttribute> attributes, IdlType type, boolean optional) {
        super(name, range, attributes);
        this.type = type;
        this.optional = optional;
    }

    public IdlType type() { return type; }
    public boolean optional() { return optional; }
}
