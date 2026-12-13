package com.github.xpenatan.jparser.idl.model;

import java.util.List;

public abstract sealed class IdlCallable extends IdlMember permits IdlMethod, IdlConstructor {
    private final List<IdlParameter> parameters;

    protected IdlCallable(String name, IdlSourceRange range, List<IdlExtendedAttribute> attributes,
                          boolean isStatic, List<IdlParameter> parameters) {
        super(name, range, attributes, isStatic);
        this.parameters = List.copyOf(parameters);
    }

    public List<IdlParameter> parameters() { return parameters; }
}
