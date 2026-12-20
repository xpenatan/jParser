package com.github.xpenatan.jparser.model;

import com.github.xpenatan.jparser.idl.IdlParser;
import com.github.xpenatan.jparser.idl.model.IdlFile;
import com.github.xpenatan.jparser.model.Recipe.Ref;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.lang.model.SourceVersion;

import static com.github.xpenatan.jparser.model.Recipe.identifier;

public final class LibraryReader {
    private LibraryReader() {
    }

    public static Recipe read(Path builder, LibraryDefinition definition) throws IOException {
        return readBindings(builder, definition).recipe();
    }

    public record Bindings(Recipe recipe, BinderInput binderInput) {}

    public static Bindings readBindings(Path builder, LibraryDefinition definition) throws IOException {
        validateDefinition(definition);
        IdlFile file = null;
        if (definition.idl() != null) {
            String text = Files.readString(builder.resolve(definition.idl()));
            file = IdlParser.parse(definition.idl(), text);
        }
        return resolveBindings(builder, definition, file);
    }

    /** Resolves a parsed WebIDL file together with this library's base Java bindings. */
    public static Bindings readBindings(Path builder, LibraryDefinition definition, IdlFile file) throws IOException {
        validateDefinition(definition);
        return resolveBindings(builder, definition, file);
    }

    private static Bindings resolveBindings(Path builder, LibraryDefinition definition, IdlFile file) throws IOException {
        Path root = builder.toAbsolutePath().normalize();
        Map<String, Ref> references = importedTypes(definition);
        var idl = List.<BindingDeclaration>of();
        BinderInput binderInput = null;
        Map<String, String> prefixes = Map.of();
        List<Ref> enumerations = List.of();
        if (file != null) {
            var bindings = new IdlBindings(file, definition, references);
            idl = bindings.declarations();
            prefixes = bindings.prefixes();
            enumerations = file.enums().stream().map(e -> references.get(e.name())).toList();
            binderInput = BinderInput.merge(file, bindings.sdkTypes(), prefixes);
        }
        var bases = BaseReader.read(root, root.resolve(definition.base()));
        var declarations = BindingDeclarations.merge(idl, bases.methods());
        if (declarations.isEmpty()) {
            throw new IllegalArgumentException(root + ": no binding declarations in the IDL or base Java sources");
        }

        var resolved = BufferBinding.annotate(file, CallbackOperations.expand(definition, OperationResolver.resolve(definition, declarations)));
        var operations = withEnumGetters(definition, resolved, enumerations);
        if (definition.obfuscateBindings()) operations = obfuscate(definition.library(), operations);
        for (var op : operations) {
            if (op.reference() != null && op.reference().byValue() && operations.stream().noneMatch(
                    candidate -> candidate.owner().equals(op.reference().cppType()) && candidate.kind() == Recipe.Kind.DESTROY)) {
                throw new IllegalArgumentException("A value result requires a disposable " + op.reference().cppType());
            }
        }
        validateDependencies(definition, references);
        var dependencies = List.copyOf(definition.dependencies());
        String fingerprint = RecipeIO.fingerprint(definition.abiMajor(), operations, dependencies);
        if (definition.settings() != null) fingerprint = definition.settings().fingerprint(fingerprint);
        var recipe = new Recipe(Recipe.SCHEMA, definition.library(), definition.javaPackage(), definition.facade(),
                definition.abiMajor(), definition.header(), operations, dependencies, fingerprint,
                definition.webHost(), definition.webMain(), includes(definition.cHeader(), "C", bases.includes()),
                includes(definition.header(), "CPP", bases.includes()), definition.obfuscateBindings(), prefixes, enumerations, definition.settings());
        return new Bindings(recipe, binderInput);
    }

    // Hidden operations share the normal exports, ABI fingerprint and backend adapters.
    private static List<Recipe.Operation> withEnumGetters(LibraryDefinition definition, List<Recipe.Operation> resolved, List<Ref> enums) {
        if (enums.isEmpty()) return resolved;
        var operations = new java.util.ArrayList<>(resolved);
        String prefix = "jp_" + definition.library() + "_v" + definition.abiMajor() + "_enum_";
        for (var type : enums) {
            for (int i = 0; i < type.enumValues().size(); i++) {
                String constant = type.enumValues().get(i);
                String name = "get_" + type.enumNames().get(i);
                String source = "<enum " + type.cppType() + ">";
                var body = new Recipe.Block("CPP", "NATIVE", "return static_cast<int32_t>(" + constant + ");", source, 0);
                operations.add(new Recipe.Operation(type.cppType(), name, "", Recipe.Kind.STATIC, NativeType.INT,
                        List.of(), prefix + type.cppType() + "_" + name, false, source, 0, List.of(body), false, false, null));
            }
        }
        return List.copyOf(operations);
    }

    private static List<Recipe.Operation> obfuscate(String library, List<Recipe.Operation> operations) {
        // Authored native bodies may refer to exported entry points by their explicit spelling.
        var authoredNames = new java.util.HashSet<String>();
        var identifier = java.util.regex.Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
        for (var op : operations) {
            for (var block : op.blocks()) identifier.matcher(block.body()).results().forEach(match -> authoredNames.add(match.group()));
        }
        return operations.stream().map(op -> op.obfuscated(library, op.external() || authoredNames.contains(op.symbol()) || authoredNames.contains("_" + op.symbol()))).toList();
    }

    private static List<String> includes(String primary, String language, List<Recipe.Block> blocks) {
        var headers = new java.util.LinkedHashSet<String>();
        headers.add("<" + primary + ">");
        for (var block : blocks) {
            if (block.target().equals(language)) block.body().lines().forEach(headers::add);
        }
        return List.copyOf(headers);
    }

    private static void validateDefinition(LibraryDefinition definition) {
        identifier(definition.library(), "library");
        if (!SourceVersion.isName(definition.javaPackage())) {
            throw new IllegalArgumentException("Invalid Java package " + definition.javaPackage());
        }
        identifier(definition.facade(), "facade");
        if (definition.abiMajor() < 1) {
            throw new IllegalArgumentException("abiMajor must be positive");
        }
        validateHeader(definition.header());
        validateHeader(definition.cHeader());
    }

    private static void validateHeader(String header) {
        if (!header.matches("[A-Za-z0-9_./+-]+") || header.startsWith("/") || Arrays.asList(header.split("/")).contains("..")) {
            throw new IllegalArgumentException("Invalid SDK header " + header);
        }
    }

    private static Map<String, Ref> importedTypes(LibraryDefinition definition) {
        var imports = new HashMap<String, Ref>();
        for (var ref : definition.imports()) {
            identifier(ref.cppType(), "imported native type");
            if (!SourceVersion.isName(ref.javaType())) {
                throw new IllegalArgumentException("Invalid imported Java type " + ref.javaType());
            }
            if (imports.put(ref.cppType(), ref) != null) {
                throw new IllegalArgumentException("Duplicate imported type " + ref.cppType());
            }
        }
        return imports;
    }

    private static void validateDependencies(LibraryDefinition definition, Map<String, Ref> references) {
        String library = definition.library();
        var dependencies = definition.dependencies();
        for (Ref ref : references.values()) {
            if (!ref.library().equals(library) && dependencies.stream().noneMatch(d -> d.library().equals(ref.library()))) {
                throw new IllegalArgumentException(library + " imported " + ref.javaType() + " without its native dependency " + ref.library());
            }
        }
        String host = definition.webHost();
        if (host.isEmpty()) {
            if (!dependencies.isEmpty()) {
                throw new IllegalArgumentException(library + " must name the shared webHost for its dependencies");
            }
        } else {
            identifier(host, "webHost");
            if (definition.webMain() || dependencies.stream().noneMatch(d -> d.library().equals(host))) {
                throw new IllegalArgumentException(library + " must declare its webHost as a dependency");
            }
        }
    }

}
