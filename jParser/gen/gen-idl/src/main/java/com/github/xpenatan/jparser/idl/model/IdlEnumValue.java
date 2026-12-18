package com.github.xpenatan.jparser.idl.model;

/** An enum string, including any C++ scope such as TestMode::Reading. */
public final class IdlEnumValue {
    private final String value;
    private final String javaName;
    private final IdlSourceRange range;

    public IdlEnumValue(String value, IdlSourceRange range) {
        this(value, range, null);
    }

    public IdlEnumValue(String value, IdlSourceRange range, String javaName) {
        this.value = value;
        this.javaName = javaName;
        this.range = range;
    }

    public String value() { return value; }
    public IdlSourceRange range() { return range; }

    public String javaName() { return javaName == null ? name() : javaName; }
    public String name() {
        return value.substring(value.lastIndexOf(':') + 1);
    }
}
