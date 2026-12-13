package com.github.xpenatan.jparser.idl.model;

/** Character offsets (end exclusive) and one-based lines in the original WebIDL file. */
public final class IdlSourceRange {
    private final int start;
    private final int end;
    private final int line;
    private final int endLine;

    public IdlSourceRange(int start, int end, int line, int endLine) {
        this.start = start;
        this.end = end;
        this.line = line;
        this.endLine = endLine;
    }

    public int start() { return start; }
    public int end() { return end; }
    public int line() { return line; }
    public int endLine() { return endLine; }
}
