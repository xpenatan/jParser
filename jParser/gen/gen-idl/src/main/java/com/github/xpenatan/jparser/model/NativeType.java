package com.github.xpenatan.jparser.model;

import java.util.Arrays;

public enum NativeType {
    VOID("void", "void", "V", "void", null),
    BOOL("boolean", "uint8_t", "Z", "jboolean", "JAVA_BOOLEAN"),
    BYTE("byte", "int8_t", "B", "jbyte", "JAVA_BYTE"),
    CHAR("char", "uint16_t", "C", "jchar", "JAVA_CHAR"),
    SHORT("short", "int16_t", "S", "jshort", "JAVA_SHORT"),
    INT("int", "int32_t", "I", "jint", "JAVA_INT"),
    LONG("long", "int64_t", "J", "jlong", "JAVA_LONG"),
    HANDLE("long", "uint64_t", "J", "jlong", "JAVA_LONG"),
    FLOAT("float", "float", "F", "jfloat", "JAVA_FLOAT"),
    DOUBLE("double", "double", "D", "jdouble", "JAVA_DOUBLE"),
    STRING("String", "uint64_t", "Ljava/lang/String;", "jstring", null),
    BUFFER("java.nio.ByteBuffer", "uint64_t", "Ljava/nio/ByteBuffer;", "jobject", null),
    POINTER("long", "uint64_t", "J", "jlong", null),
    LISTENER("IntListener", "uint64_t", "LIntListener;", "jobject", null),
    REFERENCE("long", "uint64_t", "L", "jobject", null);

    public boolean usesBytes() { return this == STRING || this == BUFFER; }
    public NativeType wire() { return this == POINTER || usesBytes() || this == LISTENER || this == REFERENCE ? HANDLE : this; }

    public final String java, c, descriptor, jni, layout;

    NativeType(String java, String c, String descriptor, String jni, String layout) {
        this.java = java;
        this.c = c;
        this.descriptor = descriptor;
        this.jni = jni;
        this.layout = layout;
    }

    public static NativeType fromIdl(String name) {
        return switch (name) {
            case "void" -> VOID;
            case "boolean" -> BOOL;
            case "byte", "octet" -> BYTE;
            case "short", "unsigned short" -> SHORT;
            case "long", "unsigned long" -> INT;
            case "long long", "unsigned long long" -> LONG;
            case "float" -> FLOAT;
            case "double" -> DOUBLE;
            case "DOMString", "USVString" -> STRING;
            case "ByteBuffer" -> BUFFER;
            case "any", "VoidPtr" -> POINTER;
            case "IntListener" -> LISTENER;
            default -> throw new IllegalArgumentException("Unsupported WebIDL type '" + name + "'");
        };
    }

    public static NativeType fromJava(String name) {
        if (name.equals("ByteBuffer")) return BUFFER;
        if (name.equals("IntConsumer")) return LISTENER;
        if (name.equals("java.lang.String")) return STRING;
        return Arrays.stream(values()).filter(type -> type.java.equals(name)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unsupported binding type '" + name + "'"));
    }
}
