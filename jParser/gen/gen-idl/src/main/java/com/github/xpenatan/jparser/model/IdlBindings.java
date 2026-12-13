package com.github.xpenatan.jparser.model;

import com.github.xpenatan.jparser.idl.model.IdlAttribute;
import com.github.xpenatan.jparser.idl.model.IdlCallable;
import com.github.xpenatan.jparser.idl.model.IdlClass;
import com.github.xpenatan.jparser.idl.model.IdlConstructor;
import com.github.xpenatan.jparser.idl.model.IdlFile;
import com.github.xpenatan.jparser.idl.model.IdlMethod;
import com.github.xpenatan.jparser.idl.model.IdlNode;
import com.github.xpenatan.jparser.idl.model.IdlParameter;
import com.github.xpenatan.jparser.model.IdlTypeResolver.Type;
import com.github.xpenatan.jparser.model.Recipe.Kind;
import com.github.xpenatan.jparser.model.Recipe.Param;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Converts the parsed class members into the operations shared by all binding generators. */
final class IdlBindings {
    private static final Set<String> MEMBER_FLAGS = Set.of("Const", "Ref", "Value", "OwnedFactory", "Status");
    private static final Set<String> MEMBER_VALUES = Set.of("BindTo", "JavaName", "Operator");
    private static final Set<String> OPERATORS = Set.of("+", "-", "*", "/", "+=", "-=", "*=", "/=", "[]");

    private final IdlFile file;
    private final IdlTypeResolver types;
    private final Map<String, Recipe.Callback> callbacks = new HashMap<>();

    IdlBindings(IdlFile file, LibraryDefinition library, Map<String, Recipe.Ref> references) {
        this.file = file;
        types = new IdlTypeResolver(file, library, references);
        for (var declaration : file.declarations()) {
            if (declaration instanceof IdlClass owner) {
                validateAttributes(owner, Set.of("NoDelete"), Set.of("JavaType", "JSImplementation"));
                String base = owner.value("JSImplementation");
                if (base != null) registerCallback(owner, base, library.javaPackage());
            } else validateAttributes(declaration, Set.of(), Set.of());
        }
    }

    Map<String, String> sdkTypes() { return types.sdkTypes(); }

    List<BindingDeclaration> declarations() {
        var result = new ArrayList<BindingDeclaration>();
        for (var owner : file.classes()) {
            if (owner.has("JSImplementation")) continue;
            if (types.isTransfer(owner)) {
                collectTransferDependencies(owner);
                continue;
            }
            boolean owned = false;
            for (var member : owner.members()) {
                validateAttributes(member, MEMBER_FLAGS, MEMBER_VALUES);
                if (member instanceof IdlAttribute field) {
                    addAttribute(owner, field, result);
                } else {
                    var callable = (IdlCallable) member;
                    addCallable(owner, callable, result);
                    owned |= callable instanceof IdlConstructor || callable.has("OwnedFactory");
                }
            }
            if (owned) result.add(new BindingDeclaration(owner.name(), "destroy", Kind.DESTROY, NativeType.VOID,
                    List.of(), file.source(), owner.range().endLine(), null, false));
        }
        return result;
    }

    private void collectTransferDependencies(IdlClass owner) {
        for (var member : owner.members()) {
            if (member instanceof IdlAttribute field) types.collectSdkType(field.type(), field);
            if (member instanceof IdlMethod method) types.collectSdkType(method.returnType(), method);
            if (member instanceof IdlCallable callable) {
                for (var p : callable.parameters()) types.collectSdkType(p.type(), p);
            }
        }
    }

    private void registerCallback(IdlClass owner, String base, String javaPackage) {
        if (!types.isDeclared(base)) throw types.error(owner, "Undeclared callback base " + base);
        var methods = owner.methods();
        var constructors = owner.constructors();
        if (methods.size() != 1 || !methods.get(0).name().equals("invoke") || methods.get(0).isStatic()
                || !owner.attributes().isEmpty() || constructors.size() > 1
                || !constructors.isEmpty() && !constructors.get(0).parameters().isEmpty())
            throw types.error(owner, "JSImplementation requires a single invoke method and an optional empty constructor");
        var method = methods.get(0);
        validateAttributes(method, Set.of("Const", "Ref", "Value"), Set.of());
        var result = types.resolve(method.returnType(), method);
        if (result.kind() == NativeType.REFERENCE || result.kind() == NativeType.LISTENER)
            throw types.error(method, "Callback return requires a value with independent ownership");
        if (method.parameters().stream().anyMatch(IdlParameter::optional)) throw types.error(method, "Callback parameters must be required");
        var params = parameters(method);
        if (isObjectArray(result) || params.stream().anyMatch(p -> p.reference() != null && p.reference().isObjectArray()))
            throw types.error(method, "A callback object array needs an explicit native array owner");
        if (params.stream().anyMatch(p -> p.type() == NativeType.LISTENER)) throw types.error(method, "Nested callback parameters are unsupported");
        var callback = new Recipe.Callback(javaPackage + "." + base, result.kind(), result.ref(), params);
        if (callbacks.putIfAbsent(base, callback) != null) throw types.error(owner, "Duplicate callback " + base);
    }

    private List<Param> parameters(IdlCallable callable) {
        var params = new ArrayList<Param>();
        var names = new HashSet<String>();
        for (var p : callable.parameters()) {
            validateAttributes(p, Set.of("Const", "Ref", "Value", "Scoped"), Set.of("MinBytes"));
            Type type = types.resolve(p.type(), p);
            if (type.kind() == NativeType.VOID || p.name().equals("self") || !names.add(p.name()))
                throw types.error(p, "Invalid or duplicate parameter " + p.name());
            int minBytes = 0;
            if (p.has("MinBytes")) {
                if (type.kind() != NativeType.BUFFER) throw types.error(p, "MinBytes requires a ByteBuffer");
                try {
                    minBytes = Integer.parseInt(p.value("MinBytes"));
                    if (minBytes < 0) throw new NumberFormatException();
                } catch (NumberFormatException invalid) {
                    throw types.error(p, "Expected a nonnegative MinBytes length");
                }
            }
            if (p.has("Scoped") && type.kind() != NativeType.LISTENER) throw types.error(p, "Scoped requires a callback parameter");
            var callback = callbacks.get(p.type().name());
            params.add(new Param(p.name(), type.kind(), minBytes, type.ref(),
                    callback != null && callback.legacyIntListener() ? null : callback, p.has("Scoped")));
        }
        return params;
    }

    private void addAttribute(IdlClass owner, IdlAttribute field, List<BindingDeclaration> output) {
        Type type = types.resolve(field.type(), field);
        if (isObjectArray(type)) throw types.error(field, "Return an owning native array with indexed object access");
        if (field.has("Status") || field.has("Operator") || type.kind() == NativeType.VOID || type.kind() == NativeType.LISTENER)
            throw types.error(field, "Invalid attribute " + field.name());
        if (field.isStatic() && type.kind() == NativeType.REFERENCE && !type.ref().byValue())
            throw types.error(field, "A borrowed result needs an owning instance");
        Kind kind = field.isStatic() ? Kind.STATIC : Kind.INSTANCE;
        String title = Recipe.title(field.name());
        output.add(new BindingDeclaration(owner.name(), "get" + title, kind, type.kind(), List.of(), file.source(),
                field.range().line(), type.ref(), false, new Recipe.Member(Recipe.MemberKind.READ_FIELD, field.name())));
        if (!field.readOnly()) output.add(new BindingDeclaration(owner.name(), "set" + title, kind, NativeType.VOID,
                List.of(new Param("value", type.kind(), 0, type.ref())), file.source(), field.range().line(),
                null, false, new Recipe.Member(Recipe.MemberKind.WRITE_FIELD, field.name())));
    }

    private void addCallable(IdlClass owner, IdlCallable callable, List<BindingDeclaration> output) {
        boolean constructor = callable instanceof IdlConstructor;
        boolean factory = callable.has("OwnedFactory");
        boolean status = callable.has("Status");
        String operator = callable.value("Operator");
        String bindTo = callable.value("BindTo");
        String javaName = callable.value("JavaName");
        var params = parameters(callable);
        Type result = callable instanceof IdlMethod method ? types.resolve(method.returnType(), method) : new Type(NativeType.VOID, null);
        if (constructor && owner.has("NoDelete")) throw types.error(callable, "Invalid owned constructor on " + owner.name());
        if (factory && (owner.has("NoDelete") || !callable.isStatic() || result.kind() != NativeType.REFERENCE
                || !result.ref().cppType().equals(owner.name()) || callable.has("Ref") || callable.has("Value")
                || operator != null || status || bindTo != null || javaName != null || result.ref().nullable()))
            throw types.error(callable, "OwnedFactory requires a static method returning an owned " + owner.name() + " pointer");
        Kind kind = constructor || factory ? Kind.CREATE : callable.isStatic() ? Kind.STATIC : Kind.INSTANCE;
        if (isObjectArray(result)) throw types.error(callable, "Return an owning native array with indexed object access");
        if (!factory && result.kind() == NativeType.REFERENCE && !result.ref().byValue() && kind != Kind.INSTANCE)
            throw types.error(callable, "A borrowed result needs an owning instance");

        int required = 0;
        while (required < params.size() && !callable.parameters().get(required).optional()) required++;
        Recipe.Member member = null;
        if (operator != null) {
            if (!OPERATORS.contains(operator)) throw types.error(callable, "Unsupported operator " + operator);
            if (kind != Kind.INSTANCE || params.size() != 1 || required != 1)
                throw types.error(callable, "An operator binding requires one operand");
            member = new Recipe.Member(Recipe.MemberKind.OPERATOR, operator);
        }
        if (bindTo != null || javaName != null) {
            if (constructor || member != null) throw types.error(callable, "Method aliases require an ordinary method");
            member = new Recipe.Member(Recipe.MemberKind.METHOD, bindTo == null ? callable.name() : bindTo);
        }
        if (factory) {
            member = new Recipe.Member(Recipe.MemberKind.FACTORY, callable.name());
            result = new Type(NativeType.VOID, null);
        }
        String name = kind == Kind.CREATE ? "create" : javaName == null ? callable.name() : javaName;
        for (int n = required; n <= params.size(); n++) {
            output.add(new BindingDeclaration(owner.name(), name, kind, result.kind(), List.copyOf(params.subList(0, n)),
                    file.source(), callable.range().line(), result.ref(), status, member));
        }
    }

    private static boolean isObjectArray(Type type) { return type.ref() != null && type.ref().isObjectArray(); }

    private void validateAttributes(IdlNode node, Set<String> flags, Set<String> values) {
        for (var attribute : node.extendedAttributes()) {
            if (!(attribute.value() == null ? flags : values).contains(attribute.name()))
                throw types.error(node, "Unsupported attribute " + attribute.name() + " on " + node.name());
            if (Set.of("BindTo", "JavaName", "JSImplementation").contains(attribute.name())
                    && !attribute.value().matches("[A-Za-z_][A-Za-z0-9_]*"))
                throw types.error(node, "Expected a name for " + attribute.name());
        }
    }
}
