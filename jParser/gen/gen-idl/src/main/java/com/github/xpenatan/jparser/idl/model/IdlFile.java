package com.github.xpenatan.jparser.idl.model;

import java.util.List;
import java.util.Map;

/** A parsed source file. Declarations and members retain their source order. */
public final class IdlFile {
    private final String source;
    private final String text;
    private final List<IdlDeclaration> declarations;
    private final Map<String, String> bases;
    private final String binderText;

    public IdlFile(String source, String text, List<IdlDeclaration> declarations) {
        this(source, text, declarations, Map.of(), text);
    }

    public IdlFile(String source, String text, List<IdlDeclaration> declarations, Map<String, String> bases, String binderText) {
        this.bases = Map.copyOf(bases);
        this.binderText = binderText;
        this.source = source;
        this.text = text;
        this.declarations = List.copyOf(declarations);
    }

    public String baseOf(String name) { return bases.get(name); }
    public String binderText() { return binderText; }
    public String source() { return source; }
    public String text() { return text; }
    public List<IdlDeclaration> declarations() { return declarations; }
    public List<IdlClass> classes() {
        return declarations.stream().filter(IdlClass.class::isInstance).map(IdlClass.class::cast).toList();
    }
    public List<IdlEnum> enums() {
        return declarations.stream().filter(IdlEnum.class::isInstance).map(IdlEnum.class::cast).toList();
    }

    public String textOf(IdlDeclaration declaration) {
        var range = declaration.range();
        return text.substring(range.start(), range.end());
    }
}
