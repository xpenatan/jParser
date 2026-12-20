package com.github.xpenatan.jparser.model;

import com.github.xpenatan.jparser.idl.model.IdlAttribute;
import com.github.xpenatan.jparser.idl.model.IdlCallable;
import com.github.xpenatan.jparser.idl.model.IdlClass;
import com.github.xpenatan.jparser.idl.model.IdlConstructor;
import com.github.xpenatan.jparser.idl.model.IdlFile;
import com.github.xpenatan.jparser.idl.model.IdlMethod;
import com.github.xpenatan.jparser.idl.model.IdlNode;
import com.github.xpenatan.jparser.idl.model.IdlParameter;
import com.github.xpenatan.jparser.idl.model.IdlType;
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
    private static final Set<String> MEMBER_FLAGS = Set.of("Const", "Ref", "Value", "OwnedFactory", "Status", "BoundsChecked", "Skip");
    private static final Set<String> MEMBER_VALUES = Set.of("BindTo", "JavaName", "Operator");
    private static final Set<String> OPERATORS = Set.of("+", "-", "*", "/", "%", "=", "+=", "-=", "*=", "/=", "%=",
            "&", "|", "^", "<<", ">>", "&=", "|=", "^=", "<<=", ">>=", "==", "!=", "<", ">", "<=", ">=", "&&", "||", "<=>", "[]");

    private final IdlFile file;
    private final IdlTypeResolver types;
    private final Map<String, String> methodNames;
    private final Map<String, String> prefixes = new HashMap<>();
    private final Map<String, Recipe.Callback> callbacks = new HashMap<>();

    IdlBindings(IdlFile file, LibraryDefinition library, Map<String, Recipe.Ref> references) {
        this.file = file;
        methodNames = library.settings() == null ? Map.of() : library.settings().methodNames();
        types = new IdlTypeResolver(file, library, references);
        for (var declaration : file.declarations()) {
            if (declaration instanceof IdlClass owner) {
                validateAttributes(owner, Set.of("NoDelete", "Skip"), Set.of("JavaType", "JSImplementation", "Prefix", "SubPackage"));
                String prefix = owner.value("Prefix");
                if (prefix != null) {
                    if (!prefix.matches("([A-Za-z_][A-Za-z_0-9]*::)+")) throw types.error(owner, "Invalid C++ Prefix " + prefix);
                    prefixes.put(owner.name(), prefix);
                }
                String base = owner.value("JSImplementation");
                if (base != null) registerCallback(owner, base, library.javaPackage());
            } else validateAttributes(declaration, Set.of(), Set.of("SubPackage"));
        }
    }

    Map<String, String> prefixes() { return Map.copyOf(prefixes); }
    Map<String, String> sdkTypes() { return types.sdkTypes(); }

    List<BindingDeclaration> declarations() {
        var result = new ArrayList<BindingDeclaration>();
        for (var owner : file.classes()) {
            if (owner.has("JSImplementation") || owner.has("Skip")) continue;
            if (types.isTransfer(owner)) {
                collectTransferDependencies(owner);
                continue;
            }
            var base = file.baseOf(owner.name());
            if (base != null) {
                result.add(new BindingDeclaration(owner.name(), "jParserUpcast", Kind.INSTANCE, NativeType.POINTER, List.of(),
                        file.source(), owner.range().line(), null, false, new Recipe.Member(Recipe.MemberKind.UPCAST, base)));
            }
            boolean owned = false;
            var overloads = new HashSet<String>();
            for (var member : owner.members()) {
                validateAttributes(member, MEMBER_FLAGS, MEMBER_VALUES);
                if (member.has("Skip")) continue;
                if (member.has("BoundsChecked") && (!(member instanceof IdlAttribute field) || !field.type().array()))
                    throw types.error(member, "BoundsChecked requires an array attribute");
                if (member instanceof IdlAttribute field) {
                    addAttribute(owner, field, result);
                } else {
                    var callable = (IdlCallable) member;
                    int required = requiredArguments(callable);
                    for (int arity = required; arity <= callable.parameters().size(); arity++) {
                        if (!overloads.add(callable.name() + "/" + arity)) {
                            throw types.error(callable, "Ambiguous Binder overload " + owner.name() + "." + callable.name()
                                    + " with " + arity + " arguments. Use distinct IDL names and BindTo.");
                        }
                    }
                    addCallable(owner, callable, required, result);
                    owned |= callable instanceof IdlConstructor || callable.has("OwnedFactory");
                }
            }
            if (owned) result.add(new BindingDeclaration(owner.name(), "destroy", Kind.DESTROY, NativeType.VOID,
                    List.of(), file.source(), owner.range().endLine(), null, false));
        }
        validateOverrides(result);
        return result;
    }

    private void validateOverrides(List<BindingDeclaration> methods) {
        record Signature(String owner, String name, List<String> arguments) {}
        var results = new HashMap<Signature, BindingDeclaration>();
        for (var method : methods) {
            if (method.kind() == Kind.INSTANCE && !method.name().equals("jParserUpcast")) {
                results.put(new Signature(method.owner(), method.name(), method.params().stream().map(Param::descriptor).toList()), method);
            }
        }
        results.forEach((signature, method) -> {
            for (String base = file.baseOf(method.owner()); base != null; base = file.baseOf(base)) {
                var parent = results.get(new Signature(base, signature.name(), signature.arguments()));
                if (parent != null && !resultDescriptor(parent).equals(resultDescriptor(method))) {
                    throw new IllegalArgumentException(file.source() + ":" + method.line() + ": Incompatible override of " + parent.key());
                }
            }
        });
    }

    private static String resultDescriptor(BindingDeclaration method) {
        return method.reference() == null ? method.result().descriptor : method.reference().descriptor();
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
        if (methods.isEmpty() || !owner.attributes().isEmpty() || constructors.size() > 1
                || !constructors.isEmpty() && !constructors.get(0).parameters().isEmpty())
            throw types.error(owner, "JSImplementation requires virtual methods and an optional empty constructor");
        var baseClass = file.classes().stream().filter(c -> c.name().equals(base)).findFirst()
                .orElseThrow(() -> types.error(owner, "Expected a callback interface for " + base));
        if (baseClass.has("JSImplementation") || types.isTransfer(baseClass))
            throw types.error(owner, "Invalid callback base " + base);
        String parent = file.baseOf(owner.name());
        if (parent != null && !parent.equals(base)) throw types.error(owner, "JSImplementation must implement " + base);
        boolean functional = methods.size() == 1 && methods.get(0).name().equals("invoke") && baseClass.members().isEmpty();
        var signatures = new ArrayList<Recipe.CallbackMethod>();
        var names = new HashSet<String>();
        for (var method : methods) {
            validateAttributes(method, Set.of("Const", "Ref", "Value", "Borrowed"), Set.of());
            if (method.isStatic() || !names.add(methodNames.getOrDefault(method.name(), method.name())))
                throw types.error(method, "JSImplementation requires distinct virtual method names");
            var result = types.resolve(method.returnType(), method);
            if (result.kind() == NativeType.LISTENER
                    || result.kind() == NativeType.REFERENCE && (functional || !method.has("Borrowed")
                    || result.ref().passing() != null || result.ref().nullable()))
                throw types.error(method, "Callback return requires a value with independent ownership or a Borrowed object pointer");
            if (method.has("Borrowed") && result.kind() != NativeType.REFERENCE)
                throw types.error(method, "Borrowed requires an object pointer result");
            if (method.parameters().stream().anyMatch(IdlParameter::optional)) throw types.error(method, "Callback parameters must be required");
            var params = parameters(method);
            if (params.stream().anyMatch(p -> p.reference() != null && p.reference().rawArray()))
                throw types.error(method, "Use a native array container for callback arguments");
            if (isObjectArray(result) || params.stream().anyMatch(p -> p.reference() != null && p.reference().isObjectArray()))
                throw types.error(method, "A callback object array needs an explicit native array owner");
            if (params.stream().anyMatch(p -> p.type() == NativeType.LISTENER)) throw types.error(method, "Nested callback parameters are unsupported");
            var declared = method.parameters().stream().map(p -> new Recipe.CallbackType(p.type().name(), p.has("Const"),
                    p.has("Ref") ? "Ref" : p.has("Value") ? "Value" : "")).toList();
            signatures.add(new Recipe.CallbackMethod(method.name(), method.has("Const"), result.kind(), result.ref(),
                    params, method.returnType().name(), declared));
        }
        var callback = new Recipe.Callback(javaPackage + "." + (functional ? base : owner.name()), base, owner.name(), signatures);
        if (callbacks.putIfAbsent(base, callback) != null) throw types.error(owner, "Duplicate callback " + base);
    }

    private List<Param> parameters(IdlCallable callable) {
        var params = new ArrayList<Param>();
        var names = new HashSet<String>();
        for (var p : callable.parameters()) {
            validateAttributes(p, Set.of("Const", "Ref", "Value", "Scoped"), Set.of("MinBytes", "Count"));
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
            if (callback != null && !p.has("Scoped") && callback.methods().stream().anyMatch(m -> m.result() == NativeType.REFERENCE))
                throw types.error(p, "A callback returning a borrowed pointer must be Scoped");
            String count = p.value("Count");
            if (count != null && !p.type().array()) throw types.error(p, "Count requires a raw array");
            if (p.type().array()) {
                String length = count == null ? "count" : count;
                var size = callable.parameters().stream().filter(arg -> arg.name().equals(length)).findFirst().orElse(null);
                if (size != null && !size.type().array() && !size.optional()
                        && Set.of("long", "unsigned long").contains(size.type().name())) count = length;
                else if (count != null) throw types.error(p, "Expected a required long parameter for Count=" + count);
            }
            params.add(new Param(p.name(), type.kind(), minBytes, type.ref(),
                    callback != null && callback.legacyIntListener() ? null : callback, p.has("Scoped"), count));
        }
        return params;
    }

    private void addAttribute(IdlClass owner, IdlAttribute field, List<BindingDeclaration> output) {
        boolean indexed = field.type().array();
        var fieldType = indexed ? new IdlType(field.type().name(), false, field.type().nullable()) : field.type();
        Type type = types.resolve(fieldType, field);
        if (isObjectArray(type)) throw types.error(field, "Return an owning native array with indexed object access");
        if (field.has("Status") || field.has("Operator") || type.kind() == NativeType.VOID || type.kind() == NativeType.LISTENER)
            throw types.error(field, "Invalid attribute " + field.name());
        if (field.isStatic() && type.kind() == NativeType.REFERENCE && !type.ref().byValue())
            throw types.error(field, "A borrowed result needs an owning instance");
        Kind kind = field.isStatic() ? Kind.STATIC : Kind.INSTANCE;
        String title = Recipe.title(field.name());
        boolean checked = field.has("BoundsChecked");
        var read = !indexed ? Recipe.MemberKind.READ_FIELD : checked ? Recipe.MemberKind.CHECKED_READ : Recipe.MemberKind.READ_INDEX;
        var write = !indexed ? Recipe.MemberKind.WRITE_FIELD : checked ? Recipe.MemberKind.CHECKED_WRITE : Recipe.MemberKind.WRITE_INDEX;
        var params = new ArrayList<Param>();
        if (indexed) params.add(new Param("index", NativeType.INT));
        output.add(new BindingDeclaration(owner.name(), "get" + title, kind, type.kind(), List.copyOf(params), file.source(),
                field.range().line(), type.ref(), false, new Recipe.Member(read, field.name())));
        if (!field.readOnly()) {
            params.add(new Param("value", type.kind(), 0, type.ref()));
            output.add(new BindingDeclaration(owner.name(), "set" + title, kind, NativeType.VOID,
                    List.copyOf(params), file.source(), field.range().line(), null, false, new Recipe.Member(write, field.name())));
        }
    }

    private static int requiredArguments(IdlCallable callable) {
        int count = 0;
        while (count < callable.parameters().size() && !callable.parameters().get(count).optional()) count++;
        return count;
    }

    private void addCallable(IdlClass owner, IdlCallable callable, int required, List<BindingDeclaration> output) {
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
        String name = javaName == null ? callable.name() : javaName;
        if (kind == Kind.CREATE) name = "create";
        else if (methodNames.containsKey(name)) {
            name = methodNames.get(name);
            if (member == null) member = new Recipe.Member(Recipe.MemberKind.METHOD, callable.name());
        }
        for (int n = required; n <= params.size(); n++) {
            output.add(new BindingDeclaration(owner.name(), name, kind, result.kind(), List.copyOf(params.subList(0, n)),
                    file.source(), callable.range().line(), result.ref(), status, member));
        }
    }

    private static boolean isObjectArray(Type type) { return type.ref() != null && type.ref().isObjectArray(); }

    private void validateAttributes(IdlNode node, Set<String> flags, Set<String> values) {
        for (var attribute : node.extendedAttributes()) {
            if (Set.of("Skip", "SubPackage", "JavaName", "JavaType", "Scoped", "Borrowed", "MinBytes", "Count", "OwnedFactory", "Status").contains(attribute.name()) && !attribute.hint())
                throw types.error(node, "Use a jParser comment for " + attribute.name());
            if (!(attribute.value() == null ? flags : values).contains(attribute.name()))
                throw types.error(node, "Unsupported attribute " + attribute.name() + " on " + node.name());
            if (Set.of("BindTo", "JavaName", "JSImplementation").contains(attribute.name())
                    && !attribute.value().matches("[A-Za-z_][A-Za-z0-9_]*"))
                throw types.error(node, "Expected a name for " + attribute.name());
        }
    }
}
