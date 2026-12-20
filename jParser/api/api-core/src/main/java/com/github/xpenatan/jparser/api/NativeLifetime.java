package com.github.xpenatan.jparser.api;

/** Common lifetime of generated handles, callback scopes and owned storage. */
public interface NativeLifetime {
    boolean jParserAlive();

    /** Generated children use their owner's scope to pin the entire chain during a native call. */
    default NativeBuffer.Scope jParserBufferScope() { return null; }
}
