package com.github.xpenatan.jparser.api;

/** A binding operation or a native object lifetime check failed. */
public final class JParserException extends RuntimeException {
    public JParserException(String message) {
        super(message);
    }

    public JParserException(String message, Throwable cause) {
        super(message, cause);
    }
}
