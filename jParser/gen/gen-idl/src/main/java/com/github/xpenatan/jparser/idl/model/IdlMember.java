package com.github.xpenatan.jparser.idl.model;

import java.util.List;

public abstract sealed class IdlMember extends IdlNode permits IdlCallable, IdlAttribute {
    private final boolean isStatic;

    protected IdlMember(String name, IdlSourceRange range, List<IdlExtendedAttribute> attributes, boolean isStatic) {
        super(name, range, attributes);
        this.isStatic = isStatic;
    }

    public boolean isStatic() { return isStatic; }
}
