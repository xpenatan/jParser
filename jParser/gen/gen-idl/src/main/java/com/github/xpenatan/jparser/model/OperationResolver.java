package com.github.xpenatan.jparser.model;

import com.github.xpenatan.jparser.model.Recipe.Block;
import com.github.xpenatan.jparser.model.Recipe.Kind;
import com.github.xpenatan.jparser.model.Recipe.Operation;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static com.github.xpenatan.jparser.model.Recipe.identifier;

final class OperationResolver {
    private final String library;
    private final String symbolPrefix;
    private final boolean qualifyOwner;
    private final Map<String, Long> overloads;
    private final Map<String, Long> wireOverloads;
    private final Map<String, String> symbolOverrides;
    private final Map<String, String> nativeNames;
    private final Set<String> methodKeys = new HashSet<>();
    private final Set<String> symbols = new HashSet<>();

    private OperationResolver(LibraryDefinition definition, List<BindingDeclarations.Method> methods) {
        library = definition.library();
        symbolPrefix = "jp_" + library.toLowerCase(Locale.ROOT) + "_v" + definition.abiMajor() + "_";
        var declarations = methods.stream().map(BindingDeclarations.Method::declaration).toList();
        qualifyOwner = declarations.stream().map(BindingDeclaration::owner).distinct().count() > 1;
        overloads = declarations.stream().collect(Collectors.groupingBy(d -> d.owner() + "." + d.name(), Collectors.counting()));
        wireOverloads = declarations.stream().collect(Collectors.groupingBy(OperationResolver::wireKey, Collectors.counting()));
        symbolOverrides = new HashMap<>(definition.symbols());
        nativeNames = new HashMap<>(definition.nativeMethods());
    }

    static List<Operation> resolve(LibraryDefinition definition, List<BindingDeclarations.Method> methods) {
        var resolver = new OperationResolver(definition, methods);
        var operations = new ArrayList<Operation>();
        var publicKeys = new HashSet<String>();
        var remaining = new HashSet<String>();
        if (definition.settings() != null) {
            remaining.addAll(definition.settings().chars().keySet());
            remaining.addAll(definition.settings().charResults());
        }
        for (var method : methods) {
            var op = resolver.resolveMethod(method);
            if (remaining.remove(op.key())) op = mapChars(op, definition.settings());
            operations.add(op);
            if (!op.exposed()) continue;
            for (var form : op.publicForms()) {
                String name = form.kind() == Kind.STATIC ? definition.facade() : form.owner();
                String key = name + "." + form.name() + form.parameters().stream().map(Recipe.Param::descriptor)
                        .collect(Collectors.joining("", "(", ")"));
                if (!publicKeys.add(key)) throw new IllegalArgumentException(op.source() + ":" + op.line()
                        + ": Ambiguous Java signature " + key + ". Use a distinct JavaName.");
            }
        }
        if (!remaining.isEmpty()) throw new IllegalArgumentException("Unknown char mapping " + remaining);
        if (!resolver.symbolOverrides.isEmpty() || !resolver.nativeNames.isEmpty()) {
            throw new IllegalArgumentException("Unknown binding method: " + resolver.symbolOverrides.keySet() + " " + resolver.nativeNames.keySet());
        }
        return List.copyOf(operations);
    }

    private static Operation mapChars(Operation op, GenerationSettings settings) {
        var names = new HashSet<>(settings.chars().getOrDefault(op.key(), java.util.Set.of()));
        var params = new ArrayList<Recipe.Param>();
        for (var p : op.parameters()) {
            if (!names.remove(p.name())) params.add(p);
            else if (p.type() == NativeType.SHORT) params.add(new Recipe.Param(p.name(), NativeType.CHAR));
            else throw new IllegalArgumentException(op.key() + " expected a short parameter " + p.name());
        }
        if (!names.isEmpty()) throw new IllegalArgumentException(op.key() + " unknown char parameters " + names);
        var result = op.result();
        if (settings.charResults().contains(op.key())) {
            if (result != NativeType.SHORT) throw new IllegalArgumentException(op.key() + " expected a short result");
            result = NativeType.CHAR;
        }
        return new Operation(op.owner(), op.name(), op.nativeName(), op.kind(), result, List.copyOf(params),
                op.symbol(), op.status(), op.source(), op.line(), op.blocks(), op.external(), op.exposed(),
                op.reference(), op.hookSuffix(), op.member(), op.bindingName());
    }

    private Operation resolveMethod(BindingDeclarations.Method method) {
        BindingDeclaration declaration = method.declaration();
        String key = declaration.key();
        identifier(declaration.owner(), declaration.source());
        identifier(declaration.name(), declaration.source());
        declaration.params().forEach(parameter -> identifier(parameter.name(), declaration.source()));
        if (!methodKeys.add(key)) {
            throw new IllegalArgumentException(declaration.source() + ":" + declaration.line() + ": duplicate operation " + key);
        }
        validateContract(declaration);
        String override = symbolOverrides.remove(key);
        String symbol = override == null ? generatedSymbol(declaration) : override;
        identifier(symbol, declaration.source());
        if (!symbols.add(symbol)) {
            throw new IllegalArgumentException("Duplicate native symbol " + symbol);
        }

        String nativeName = nativeNames.remove(key);
        if (nativeName == null) {
            nativeName = declaration.source().endsWith(".java") ? "" : declaration.name();
        }
        if (!nativeName.isEmpty()) {
            identifier(nativeName, declaration.source());
        }
        validateBlocks(key, method.blocks(), method.exposed());
        if (override != null) {
            for (Block block : method.blocks()) {
                if (block.target().equals("C") || block.target().equals("CPP")) {
                    throw new IllegalArgumentException(block.source() + ":" + block.line()
                            + ": " + key + " already binds the external symbol " + symbol);
                }
            }
        }
        return new Operation(declaration.owner(), declaration.name(), nativeName, declaration.kind(), declaration.result(),
                declaration.params(), symbol, declaration.status(), declaration.source(), declaration.line(),
                method.blocks(), override != null, method.exposed() &&
                (declaration.member() == null || declaration.member().kind() != Recipe.MemberKind.UPCAST), declaration.reference(), wireOverloads.get(wireKey(declaration)) > 1 ? typeSuffix(declaration) : null, declaration.member());
    }

    private static String wireKey(BindingDeclaration declaration) {
        return declaration.owner() + "." + declaration.name() + "(" + declaration.params().stream()
                .map(p -> p.type().wire().descriptor).collect(Collectors.joining()) + ")";
    }

    private static String typeSuffix(BindingDeclaration declaration) {
        String descriptor = declaration.params().stream().map(Recipe.Param::descriptor).collect(Collectors.joining());
        return "_" + descriptor.replace("_", "_1").replace(";", "_2").replace("[", "_3").replace('/', '_');
    }

    private String generatedSymbol(BindingDeclaration declaration) {
        String owner = qualifyOwner ? declaration.owner().toLowerCase(Locale.ROOT) + "_" : "";
        String symbol = symbolPrefix + owner + declaration.name();
        if (overloads.get(declaration.owner() + "." + declaration.name()) == 1) {
            return symbol;
        }
        if (wireOverloads.get(wireKey(declaration)) > 1) return symbol + "_p" + typeSuffix(declaration);
        String parameters = declaration.params().stream().map(p -> p.type().descriptor.startsWith("L")
                ? p.type().name() : p.type().descriptor).collect(Collectors.joining());
        return symbol + "_p" + parameters;
    }

    private void validateContract(BindingDeclaration declaration) {
        if (declaration.status() && (declaration.result() != NativeType.VOID
                || declaration.kind() == Kind.CREATE || declaration.kind() == Kind.DESTROY)) {
            throw new IllegalArgumentException("Status return requires a void Java result: " + declaration.key());
        }
        boolean takesRetainedListener = declaration.params().stream().anyMatch(p -> p.type() == NativeType.LISTENER && !p.scoped());
        boolean registration = declaration.kind() == Kind.INSTANCE && declaration.result() == NativeType.VOID
                && declaration.params().size() == 1 && !declaration.status();
        if (declaration.result() == NativeType.LISTENER || (takesRetainedListener && !registration)) {
            throw new IllegalArgumentException(declaration.source() + ":" + declaration.line()
                    + ": IntListener registration requires a void instance method with one listener. Use [Scoped] for a callback used only during the call");
        }
        for (var p : declaration.params()) {
            if (p.callback() == null) continue;
            for (var arg : p.callback().methods().stream().flatMap(m -> m.parameters().stream()).toList()) {
                if (arg.type() == NativeType.REFERENCE && !arg.reference().library().equals(library))
                    throw new IllegalArgumentException("Borrowed callback argument needs an owner in " + arg.reference().library());
            }
        }
        if (declaration.reference() != null && !declaration.reference().library().equals(library)) {
            throw new IllegalArgumentException("Borrowed result needs an owner in " + declaration.reference().library());
        }
    }

    private static void validateBlocks(String key, List<Block> blocks, boolean exposed) {
        var replacements = new HashSet<String>();
        boolean hasCompiledBody = false;
        for (Block block : blocks) {
            if (block.target().equals("C") || block.target().equals("CPP")) {
                if (hasCompiledBody) throw new IllegalArgumentException(block.source() + ":" + block.line()
                        + ": choose one C or CPP implementation for " + key);
                hasCompiledBody = true;
            }
            if (!block.command().startsWith("ADD") && !replacements.add(block.target())) {
                throw new IllegalArgumentException(block.source() + ":" + block.line() + ": conflicting " + block.target() + " binding for " + key);
            }
            if (exposed && block.command().equals("REMOVE")) {
                throw new IllegalArgumentException(block.source() + ":" + block.line() + ": cannot remove public operation " + key);
            }
        }
    }

}
