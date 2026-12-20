package com.github.xpenatan.jparser.idl;

/** Selects the Java method name while retaining the IDL and C++ spellings. */
@FunctionalInterface
public interface IDLRenaming {
    String getIDLMethodName(String methodName);
}
