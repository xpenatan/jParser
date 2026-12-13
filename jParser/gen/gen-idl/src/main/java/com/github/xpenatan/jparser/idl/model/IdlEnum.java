package com.github.xpenatan.jparser.idl.model;

import java.util.List;

public final class IdlEnum extends IdlDeclaration {
    private final List<IdlEnumValue> values;

    public IdlEnum(String name, IdlSourceRange range, List<IdlExtendedAttribute> attributes, List<IdlEnumValue> values) {
        super(name, range, attributes);
        this.values = List.copyOf(values);
    }

    public List<IdlEnumValue> values() { return values; }
}
