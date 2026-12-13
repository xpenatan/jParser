package com.github.xpenatan.jparser.idl.model;

import java.util.List;

/** A WebIDL interface, including transfer interfaces and JSImplementation callback classes. */
public final class IdlClass extends IdlDeclaration {
    private final List<IdlMember> members;

    public IdlClass(String name, IdlSourceRange range, List<IdlExtendedAttribute> attributes, List<IdlMember> members) {
        super(name, range, attributes);
        this.members = List.copyOf(members);
    }

    public List<IdlMember> members() { return members; }
    public List<IdlMethod> methods() { return membersOf(IdlMethod.class); }
    public List<IdlConstructor> constructors() { return membersOf(IdlConstructor.class); }
    public List<IdlAttribute> attributes() { return membersOf(IdlAttribute.class); }

    private <T extends IdlMember> List<T> membersOf(Class<T> type) {
        return members.stream().filter(type::isInstance).map(type::cast).toList();
    }
}
