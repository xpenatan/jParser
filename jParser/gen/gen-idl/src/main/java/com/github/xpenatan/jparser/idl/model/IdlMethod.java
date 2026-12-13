package com.github.xpenatan.jparser.idl.model;

import java.util.List;

public final class IdlMethod extends IdlCallable {
    private final IdlType returnType;

    public IdlMethod(String name, IdlSourceRange range, List<IdlExtendedAttribute> attributes,
                     boolean isStatic, IdlType returnType, List<IdlParameter> parameters) {
        super(name, range, attributes, isStatic, parameters);
        this.returnType = returnType;
    }

    public IdlType returnType() { return returnType; }
}
