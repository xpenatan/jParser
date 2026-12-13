package com.github.xpenatan.jparser.idl.model;

import java.util.List;

/** A top-level declaration in an IDL file. */
public abstract sealed class IdlDeclaration extends IdlNode permits IdlClass, IdlEnum {
    protected IdlDeclaration(String name, IdlSourceRange range, List<IdlExtendedAttribute> attributes) {
        super(name, range, attributes);
    }
}
