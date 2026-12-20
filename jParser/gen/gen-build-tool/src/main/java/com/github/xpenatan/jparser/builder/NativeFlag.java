package com.github.xpenatan.jparser.builder;

import java.io.Serializable;

/** One ordered compiler or linker setting in a native build request. */
record NativeFlag(Kind kind, String value) implements Serializable {
    enum Kind { C, CPP, LINK }
}
