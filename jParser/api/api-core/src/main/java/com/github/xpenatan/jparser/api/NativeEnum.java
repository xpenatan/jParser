package com.github.xpenatan.jparser.api;

/**
 * An enum backed by a native integer. Each enum type shares one temporary CUSTOM
 * value across all threads. Consume it immediately. Another combination or an
 * unknown native result of the same type overwrites it, even on the same thread.
 */
public interface NativeEnum<T extends NativeEnum<T>> {
    int getValue();
    T getCustom();

    /** Updates the temporary CUSTOM value. Named constants are immutable. */
    T setValue(int value);

    default T or(T other) {
        return getCustom().setValue(getValue() | other.getValue());
    }

    default T and(T other) {
        return getCustom().setValue(getValue() & other.getValue());
    }

    /** Returns true if any of the given bits are set. */
    default boolean contains(T flag) {
        return (getValue() & flag.getValue()) != 0;
    }

    default boolean isEqual(T other) {
        return getValue() == other.getValue();
    }

    default boolean isNotEqual(T other) {
        return !isEqual(other);
    }
}
