package com.github.xpenatan.jparser.builder;

import java.io.File;

/** A file or directory together with its destination in a library archive. */
public record ArchiveInput(File source, String prefix, String fileName) {
    public ArchiveInput(File source) { this(source, "", null); }
    public ArchiveInput(File source, String prefix) { this(source, prefix, null); }

    public File getSource() { return source; }
    public String getPrefix() { return prefix; }
    public String getFileName() { return fileName; }
}
