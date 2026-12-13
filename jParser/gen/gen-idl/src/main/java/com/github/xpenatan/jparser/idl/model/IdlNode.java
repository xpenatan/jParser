package com.github.xpenatan.jparser.idl.model;

import java.util.List;

/** Common source information for named WebIDL declarations and their members. */
public abstract class IdlNode {
    private final String name;
    private final IdlSourceRange range;
    private final List<IdlExtendedAttribute> extendedAttributes;

    protected IdlNode(String name, IdlSourceRange range, List<IdlExtendedAttribute> extendedAttributes) {
        this.name = name;
        this.range = range;
        this.extendedAttributes = List.copyOf(extendedAttributes);
    }

    public String name() { return name; }
    public IdlSourceRange range() { return range; }
    public List<IdlExtendedAttribute> extendedAttributes() { return extendedAttributes; }

    public boolean has(String attribute) {
        return extendedAttributes.stream().anyMatch(a -> a.name().equals(attribute));
    }

    public String value(String attribute) {
        for (int i = extendedAttributes.size() - 1; i >= 0; i--) {
            var entry = extendedAttributes.get(i);
            if (entry.name().equals(attribute)) return entry.value();
        }
        return null;
    }
}
