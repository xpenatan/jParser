package com.github.xpenatan.jparser.idl.model;

import java.util.List;

/** A named Binder constructor such as void SampleValue(long value). */
public final class IdlConstructor extends IdlCallable {
    public IdlConstructor(String name, IdlSourceRange range, List<IdlExtendedAttribute> attributes, List<IdlParameter> parameters) {
        super(name, range, attributes, false, parameters);
    }
}
