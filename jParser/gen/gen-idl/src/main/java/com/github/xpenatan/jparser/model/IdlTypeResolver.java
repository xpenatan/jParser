package com.github.xpenatan.jparser.model;

import com.github.xpenatan.jparser.idl.model.IdlClass;
import com.github.xpenatan.jparser.idl.model.IdlEnum;
import com.github.xpenatan.jparser.idl.model.IdlEnumValue;
import com.github.xpenatan.jparser.idl.model.IdlFile;
import com.github.xpenatan.jparser.idl.model.IdlNode;
import com.github.xpenatan.jparser.idl.model.IdlType;
import com.github.xpenatan.jparser.idl.model.IdlParameter;
import com.github.xpenatan.jparser.model.Recipe.Ref;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Resolves authored WebIDL names after every interface and enum has been parsed. */
final class IdlTypeResolver {
    record Type(NativeType kind, Ref ref) {}

    private static final Map<String, String> STANDARD_TRANSFERS = Map.of(
            "NativeText", "DOMString", "NativeBytes", "ByteBuffer", "NativeWide", "unsigned long long",
            "NativeBools", "boolean[]", "NativeOctets", "octet[]", "NativeShorts", "short[]",
            "NativeInts", "long[]", "NativeLongs", "long long[]", "NativeFloats", "float[]", "NativeDoubles", "double[]");

    private static final String OBJECT_ARRAY = "NativeObjects_";
    private final IdlFile file;
    private final LibraryDefinition library;
    private final Map<String, Ref> references;
    private final Set<String> callbackNames = new HashSet<>();
    private final Map<String, IdlClass> transferClasses = new LinkedHashMap<>();
    private final Map<String, Type> transfers = new HashMap<>();
    private final Set<String> resolving = new HashSet<>();
    private final Map<String, String> sdkTypes = new LinkedHashMap<>();

    IdlTypeResolver(IdlFile file, LibraryDefinition library, Map<String, Ref> references) {
        this.file = file;
        this.library = library;
        this.references = references;
        var names = new HashSet<String>();
        var exports = new HashSet<String>();
        for (var declaration : file.declarations()) {
            String name = declaration.name();
            if (!names.add(name)) throw error(declaration, "Duplicate declaration " + name);
            String subpackage = library.settings() == null ? null : library.settings().packages().get(name);
            if (subpackage == null) subpackage = declaration.value("SubPackage");
            if (subpackage != null && !javax.lang.model.SourceVersion.isName(subpackage))
                throw error(declaration, "Invalid SubPackage");
            String javaType = library.javaPackage() + "." + (subpackage == null ? "" : subpackage + ".") + name;
            if (declaration instanceof IdlEnum enumeration) {
                var values = enumeration.values().stream().map(IdlEnumValue::value).toList();
                var constants = enumeration.values().stream().map(IdlEnumValue::javaName).toList();
                if (new HashSet<>(constants).size() != constants.size()) throw error(enumeration, "Duplicate Java enum name");
                if (constants.contains("CUSTOM")) throw error(enumeration, "CUSTOM is reserved for temporary values. Use //[-RENAME=OtherName] after the constant.");
                for (var constant : constants) Recipe.identifier(constant, file.source() + ":" + declaration.range().line());
                for (var value : enumeration.values()) {
                    if (!exports.add(value.name())) throw new IllegalArgumentException(file.source() + ":" + value.range().line() +
                            ": Overlapping Binder enum export " + value.name());
                }
                if (references.putIfAbsent(name, new Ref(library.library(), javaType, name, values, false, null, constants)) != null)
                    throw error(enumeration, "Duplicate enum " + name);
            } else {
                references.putIfAbsent(name, new Ref(library.library(), javaType, name));
                String callback = declaration.value("JSImplementation");
                if (callback != null) callbackNames.add(callback);
            }
        }
        for (var owner : file.classes()) {
            if (owner.has("JavaType") || configuredMapping(owner.name()) != null || owner.name().equals("NativeObjects") || owner.name().startsWith(OBJECT_ARRAY))
                transferClasses.put(owner.name(), owner);
        }
        for (var owner : transferClasses.values()) transfer(owner.name(), owner);
    }

    boolean isTransfer(IdlClass owner) { return transferClasses.containsKey(owner.name()); }
    boolean isDeclared(String name) { return references.containsKey(name); }
    Map<String, String> sdkTypes() { return Map.copyOf(sdkTypes); }

    private String configuredMapping(String name) {
        return library.javaTypes().getOrDefault(name, STANDARD_TRANSFERS.get(name));
    }

    Type resolve(IdlType type, IdlNode site) {
        Type result = resolveName(type, site);
        if (type.nullable()) result = nullable(result, site);
        String passing = null;
        for (var attribute : site.extendedAttributes()) {
            if (attribute.name().equals("Ref") || attribute.name().equals("Value")) passing = attribute.name();
        }
        if (passing == null || result.kind().usesBytes()) return result;
        if (result.kind() != NativeType.REFERENCE || result.ref().nullable()) throw error(site, "Expected non-null object for " + passing);
        var ref = result.ref();
        return new Type(result.kind(), new Ref(ref.library(), ref.javaType(), ref.cppType(), null, false, passing));
    }

    private Type nullable(Type type, IdlNode site) {
        if (type.kind() != NativeType.REFERENCE) throw error(site, "Nullable type requires an object reference");
        var ref = type.ref();
        return new Type(type.kind(), new Ref(ref.library(), ref.javaType(), ref.cppType(), null, true));
    }

    private Type resolveName(IdlType type, IdlNode site) {
        String name = type.name();
        if (type.array()) {
            if (!(site instanceof IdlParameter))
                throw error(site, "A raw array result has no length. Return a native container instead");
            var element = arrayType(name, site).ref();
            if (site.has("Ref") || site.has("Value")) throw error(site, "A raw array already passes a pointer");
            String passing = site.has("Const") ? "ConstRaw" : "Raw";
            return new Type(NativeType.BUFFER, new Ref(element.library(), element.javaType(), element.cppType(), null, false, passing));
        }
        if (transferClasses.containsKey(name)) return transfer(name, site);
        if (callbackNames.contains(name)) return new Type(NativeType.LISTENER, null);
        var ref = references.get(name);
        if (ref != null) return new Type(ref.isEnum() ? NativeType.INT : NativeType.REFERENCE, ref);
        if (sdkType(name)) return transfer(name, site);
        return new Type(primitive(name, site), null);
    }

    // A projected interface still has real Binder members that can refer to SDK transfer classes.
    void collectSdkType(IdlType type, IdlNode site) {
        if (sdkType(type.name()) && !references.containsKey(type.name())) transfer(type.name(), site);
    }

    private static boolean sdkType(String name) {
        return STANDARD_TRANSFERS.containsKey(name) || name.equals("NativeObjects") || name.startsWith(OBJECT_ARRAY);
    }

    private Type transfer(String name, IdlNode use) {
        Type cached = transfers.get(name);
        if (cached != null) return cached;
        if (!resolving.add(name)) throw error(use, "Circular Java type mapping for " + name);
        IdlClass declaration = transferClasses.get(name);
        IdlNode site = declaration == null ? use : declaration;
        String mapping = declaration == null ? null : declaration.value("JavaType");
        if (mapping == null) mapping = configuredMapping(name);
        if (name.startsWith(OBJECT_ARRAY)) {
            String element = name.substring(OBJECT_ARRAY.length());
            var reference = references.get(element);
            if (reference == null || reference.isEnum() || callbackNames.contains(element) || transferClasses.containsKey(element))
                throw error(site, name + " requires a declared object element, for example NativeObjects_Item for Item");
            if (mapping != null && !mapping.equals(element + "[]")) throw error(site, "Conflicting element type for " + name);
            mapping = element + "[]";
            if (declaration != null && !inferObjectArray(declaration).equals(arrayType(element, site)))
                throw error(site, "Inconsistent at(index) element for " + name);
        }
        if (mapping == null && declaration == null)
            throw error(site, "NativeObjects needs an element type. Use NativeObjects_Item for a declared Item");
        Type type = mapping == null ? inferObjectArray(declaration) : projection(mapping, site);
        if (declaration == null) {
            String element = "";
            if (name.equals("NativeObjects") || name.startsWith(OBJECT_ARRAY)) {
                if (type.ref() == null || !type.ref().isObjectArray()) throw error(site, "NativeObjects requires an array of a declared object type");
                String pointer = type.ref().cppType();
                element = pointer.substring(0, pointer.length() - 1);
            }
            sdkTypes.put(name, element);
        }
        resolving.remove(name);
        transfers.put(name, type);
        return type;
    }

    private Type inferObjectArray(IdlClass owner) {
        var getters = owner.methods().stream().filter(method -> method.name().equals("at")).toList();
        if (getters.isEmpty()) throw error(owner, "NativeObjects needs an at(index) method or an explicit Java type mapping");
        var at = getters.get(0);
        if (getters.size() != 1 || at.isStatic() || at.parameters().size() != 1 || at.parameters().get(0).optional())
            throw error(at, "NativeObjects requires one at(index) method returning an object");
        var index = at.parameters().get(0);
        Type indexType = resolve(index.type(), index);
        Type value = resolve(at.returnType(), at);
        if (indexType.kind() != NativeType.INT || indexType.ref() != null || value.kind() != NativeType.REFERENCE)
            throw error(at, "NativeObjects requires one at(index) method returning an object");
        return arrayType(value.ref().cppType(), at);
    }

    private Type projection(String mapping, IdlNode site) {
        String name = mapping.strip();
        if (name.endsWith("[]")) return arrayType(name.substring(0, name.length() - 2).strip(), site);
        boolean nullable = name.endsWith("?");
        if (nullable) name = name.substring(0, name.length() - 1).strip();
        Type type = resolveName(new IdlType(name, false, nullable), site);
        if (type.kind() == NativeType.VOID || type.kind() == NativeType.LISTENER) throw error(site, "Invalid transfer type " + name);
        return nullable ? nullable(type, site) : type;
    }

    private Type arrayType(String name, IdlNode site) {
        Ref ref = references.get(name);
        if (ref != null) {
            if (ref.isEnum()) throw error(site, "Arrays of enums require an explicit native array type");
            return new Type(NativeType.BUFFER, new Ref(library.library(), ref.javaType() + "[]", ref.cppType() + "*"));
        }
        NativeType kind = primitive(name, site);
        String element = switch (name) {
            case "octet" -> "uint8_t";
            case "unsigned short" -> "uint16_t";
            case "unsigned long" -> "uint32_t";
            case "unsigned long long" -> "uint64_t";
            case "boolean" -> "bool";
            case "byte", "short", "long", "long long", "float", "double" -> kind.c;
            default -> throw error(site, "Expected primitive array element");
        };
        return new Type(NativeType.BUFFER, new Ref(library.library(), kind.java + "[]", element));
    }

    private NativeType primitive(String name, IdlNode site) {
        try {
            return NativeType.fromIdl(name);
        } catch (IllegalArgumentException invalid) {
            throw error(site, invalid.getMessage());
        }
    }

    IllegalArgumentException error(IdlNode site, String message) {
        return new IllegalArgumentException(file.source() + ":" + site.range().line() + ": " + message);
    }
}
