package com.github.xpenatan.jparser.builder;

import com.github.xpenatan.jparser.idl.IDLRenaming;
import com.github.xpenatan.jparser.model.*;
import com.github.xpenatan.jparser.idl.IdlParser;
import java.io.*;
import java.nio.file.Files;
import java.util.*;

/** Mutable SDK input. Resolve all callbacks to data before handing a plan to Gradle. */
final class BindingPolicy {
    IDLRenaming renaming;
    FfmBindingOptions ffm;
    boolean trace;
    Boolean finalClasses;
    final Map<String,Boolean> overrides = new LinkedHashMap<>();
    final Map<String,String> packages = new LinkedHashMap<>();
    final Set<String> ownership = new LinkedHashSet<>(), results = new LinkedHashSet<>();
    final Map<String,Set<String>> owned = new LinkedHashMap<>(), chars = new LinkedHashMap<>();

    LibraryDefinition resolve(File directory, LibraryDefinition base, boolean selected) {
        var opts = selected ? ffm : null;
        var placement = new TreeMap<>(packages);
        var transfers = new TreeMap<String, Set<String>>();
        owned.forEach((key,names) -> transfers.put(key, new TreeSet<>(names)));
        try {
            String idl = base.idl() == null ? "" : Files.readString(directory.toPath().resolve(base.idl()));
            boolean annotated = idl.contains("OWNED_STRING");
            if (renaming == null && opts == null && !annotated && !trace && finalClasses == null && overrides.isEmpty()
                    && placement.isEmpty() && ownership.isEmpty() && transfers.isEmpty()
                    && chars.isEmpty() && results.isEmpty() && !idl.contains("SubPackage")
                    && !idl.contains("-BUFFER=") && !idl.contains("-INVALIDATE_BUFFERS")) return base;
            var file = base.idl() == null ? null : IdlParser.parse(base.idl(), idl);
            var methodNames = new TreeMap<String,String>();
            if (file != null) for (var type : file.classes()) {
                if (renaming != null && !type.has("Skip")) for (var method : type.methods()) {
                    if (method.has("Skip") || method.has("OwnedFactory")) continue;
                    String name = Objects.requireNonNullElse(method.value("JavaName"), method.name());
                    String javaName = renaming.getIDLMethodName(name.replaceFirst("__[0-9]+$", ""));
                    Recipe.identifier(javaName, file.source() + ":" + method.range().line());
                    if (!name.equals(javaName)) methodNames.put(name, javaName);
                }
                if (type.has("SubPackage")) placement.putIfAbsent(type.name(), type.value("SubPackage"));
            }
            for (var pkg : placement.values()) if (!javax.lang.model.SourceVersion.isName(pkg))
                throw new IllegalArgumentException("Invalid subpackage " + pkg);
            var settings = settings(opts, Map.of(), placement, transfers, methodNames);
            var model = LibraryReader.readBindings(directory.toPath(), base.withSettings(settings), file).recipe();
            if (annotated) {
                var lines = idl.lines().toList();
                var marker = java.util.regex.Pattern.compile("//\\s*\\[-OWNED_STRING=([^]]+)]");
                for (int i = 0; i < lines.size(); i++) {
                    var match = marker.matcher(lines.get(i));
                    if (!match.find()) continue;
                    int line = i+1;
                    var methods = model.operations().stream().filter(o -> o.source().equals(base.idl()) && o.line()==line).toList();
                    for (String name : match.group(1).split(",\\s*-?OWNED_STRING=")) {
                        boolean found = false;
                        for (var op : methods) if (op.parameters().stream().anyMatch(p -> p.name().equals(name.trim()))) {
                            FfmBindingOptions.add(transfers, op.key(), name.trim());
                            found = true;
                        }
                        if (!found) throw new IllegalArgumentException(base.idl()+":"+line+": invalid OWNED_STRING "+name);
                    }
                }
            }
            var classes = new TreeSet<String>();
            for (var op : model.operations()) {
                if (op.kind() == Recipe.Kind.CREATE || op.kind() == Recipe.Kind.INSTANCE) classes.add(op.owner());
                if (op.member() != null && op.member().kind() == Recipe.MemberKind.UPCAST) classes.add(op.member().name());
            }
            for (String type : overrides.keySet()) {
                if (!classes.contains(type) || overrides.get(type) && model.isBase(type))
                    throw new IllegalArgumentException("Invalid finalClass override for " + type);
            }
            for (var type : ownership) {
                if (model.isBase(type) || model.upcast(type) != null
                        || model.forOwner(type).stream().anyMatch(Recipe.Operation::registersListener)
                        || model.forOwner(type).stream().noneMatch(o -> o.kind() == Recipe.Kind.DESTROY))
                    throw new IllegalArgumentException("manualOwnership requires an independently disposable class: " + type);
            }
            model.enumTypes().forEach(t -> classes.add(t.cppType()));
            for (var name : placement.keySet()) if (!classes.contains(name))
                throw new IllegalArgumentException("Unknown subPackage type " + name);
            for (var entry : List.copyOf(transfers.keySet())) {
                var op = model.operations().stream().filter(o -> o.key().equals(entry)).findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("Unknown owned string method " + entry));
                for (var param : List.copyOf(transfers.get(entry))) {
                    if (!op.exposed() || op.external() || op.blocks().stream().anyMatch(block -> block.command().equals("NATIVE"))
                            || op.member() != null && op.member().kind() != Recipe.MemberKind.METHOD
                            || op.parameters().stream().noneMatch(p -> p.name().equals(param) && p.type() == NativeType.STRING))
                        throw new IllegalArgumentException("Invalid owned string " + entry + " " + param);
                    for (var sibling : model.operations()) if (sibling.owner().equals(op.owner()) && sibling.name().equals(op.name())
                            && sibling.line() == op.line() && sibling.source().equals(op.source())
                            && sibling.parameters().stream().anyMatch(p -> p.name().equals(param) && p.type()==NativeType.STRING))
                        FfmBindingOptions.add(transfers, sibling.key(), param);
                }
            }
            settings = settings(opts, Map.of(), placement, transfers, methodNames);
            if (opts == null) return base.withSettings(settings);
            var plain = base.obfuscateBindings()
                    ? LibraryReader.readBindings(directory.toPath(), base.readable().withSettings(settings), file).recipe()
                    : model;
            return base.withSettings(settings(opts, opts.resolve(model, plain, settings), placement, transfers, methodNames));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private GenerationSettings settings(FfmBindingOptions opts, Map<String,GenerationSettings.Call> calls,
                                        Map<String,String> placement, Map<String,Set<String>> transfers,
                                        Map<String,String> methodNames) {
        return new GenerationSettings(calls, opts != null && opts.log, opts != null && opts.map,
                opts != null && opts.helper, opts != null && opts.utils, trace, finalClasses, overrides,
                placement, ownership, transfers, chars, results, methodNames);
    }
}
