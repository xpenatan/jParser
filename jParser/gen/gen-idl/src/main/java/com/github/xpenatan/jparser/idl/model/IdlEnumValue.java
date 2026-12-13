package com.github.xpenatan.jparser.idl.model;

/** An enum string, including any C++ scope such as TestMode::Reading. */
public final class IdlEnumValue {
    private final String value;
    private final IdlSourceRange range;

    public IdlEnumValue(String value, IdlSourceRange range) {
        this.value = value;
        this.range = range;
    }

    public String value() { return value; }
    public IdlSourceRange range() { return range; }

    public String name() {
        return value.substring(value.lastIndexOf(':') + 1);
    }
}
