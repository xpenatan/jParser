package com.github.xpenatan.jparser.idl.model;

/** A Binder extended attribute or a jParser hint written in a comment. */
public final class IdlExtendedAttribute {
    private final String name;
    private final String value;
    private final boolean hint;

    public IdlExtendedAttribute(String name, String value, boolean hint) {
        this.name = name;
        this.value = value;
        this.hint = hint;
    }

    public String name() { return name; }
    public String value() { return value; }
    public boolean hint() { return hint; }
}
