package com.github.xpenatan.jparser.builder;

import java.io.Serializable;

/** One ordered compiler, linker or preprocessor setting in a native build request. */
record NativeFlag(Kind kind, String value) implements Serializable {
    enum Kind { C, CPP, LINK, DEFINE, CPP_STANDARD }
}
