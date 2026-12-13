package com.github.xpenatan.jparser.idl.model;

import java.util.List;

public final class IdlAttribute extends IdlMember {
    private final IdlType type;
    private final boolean readOnly;

    public IdlAttribute(String name, IdlSourceRange range, List<IdlExtendedAttribute> attributes,
                        boolean isStatic, IdlType type, boolean readOnly) {
        super(name, range, attributes, isStatic);
        this.type = type;
        this.readOnly = readOnly;
    }

    public IdlType type() { return type; }
    public boolean readOnly() { return readOnly; }
}
