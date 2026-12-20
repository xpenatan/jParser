package com.github.xpenatan.jparser.api;

/** A native object handle. Its address identifies the object, not necessarily its data. */
public interface NativeObject extends NativeLifetime {
    long jParserHandle(String target);
}
