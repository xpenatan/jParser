package com.github.xpenatan.jparser.idl.model;

/** The WebIDL spelling before Java or native type mapping. */
public final class IdlType {
    private final String name;
    private final boolean array;
    private final boolean nullable;

    public IdlType(String name, boolean array, boolean nullable) {
        this.name = name;
        this.array = array;
        this.nullable = nullable;
    }

    public String name() { return name; }
    public boolean array() { return array; }
    public boolean nullable() { return nullable; }
}
