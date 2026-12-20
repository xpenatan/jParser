package com.github.xpenatan.jparser.model;

import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.stream.Collectors;
import javax.lang.model.SourceVersion;

public record Recipe(int schema, String library, String javaPackage, String facade, int abiMajor,
                     String header, List<Operation> operations, List<Dependency> dependencies, String abiFingerprint,
                     String webHost, boolean webMain, List<String> cIncludes, List<String> cppIncludes, boolean obfuscateBindings,
                     Map<String, String> prefixes, List<Ref> enumerations, GenerationSettings settings) {
    public GenerationSettings.Call ffmCall(Operation op) {
        return settings == null ? null : settings.calls().get(op.key());
    }

    public String ffmSymbol(Operation op) {
        var call = ffmCall(op);
        return call == null ? op.ffmSymbol() : call.symbol();
    }

    public boolean ownedString(Operation op, String param) {
        return settings != null && settings.ownedStrings().getOrDefault(op.key(), java.util.Set.of()).contains(param);
    }

    public Recipe(int schema, String library, String javaPackage, String facade, int abiMajor, String header,
                  List<Operation> operations, List<Dependency> dependencies, String abiFingerprint,
                  String webHost, boolean webMain, List<String> cIncludes, List<String> cppIncludes, boolean obfuscateBindings,
                  Map<String,String> prefixes, List<Ref> enumerations) {
        this(schema, library, javaPackage, facade, abiMajor, header, operations, dependencies, abiFingerprint,
                webHost, webMain, cIncludes, cppIncludes, obfuscateBindings, prefixes, enumerations, null);
    }

    public Recipe {
        prefixes = prefixes == null ? Map.of() : java.util.Collections.unmodifiableMap(new java.util.TreeMap<>(prefixes));
        enumerations = enumerations == null ? List.of() : List.copyOf(enumerations);
        prefixes.forEach((name, prefix) -> {
            identifier(name, "Prefix");
            if (!prefix.matches("([A-Za-z_][A-Za-z_0-9]*::)+")) throw new IllegalArgumentException("Invalid Prefix " + prefix);
        });
    }

    public Recipe(int schema, String library, String javaPackage, String facade, int abiMajor, String header,
                  List<Operation> operations, List<Dependency> dependencies, String abiFingerprint,
                  String webHost, boolean webMain, List<String> cIncludes, List<String> cppIncludes, boolean obfuscateBindings) {
        this(schema, library, javaPackage, facade, abiMajor, header, operations, dependencies, abiFingerprint,
                webHost, webMain, cIncludes, cppIncludes, obfuscateBindings, Map.of(), List.of());
    }

    public Recipe(int schema, String library, String javaPackage, String facade, int abiMajor, String header,
                  List<Operation> operations, List<Dependency> dependencies, String abiFingerprint,
                  String webHost, boolean webMain, List<String> cIncludes, List<String> cppIncludes) {
        this(schema, library, javaPackage, facade, abiMajor, header, operations, dependencies, abiFingerprint,
                webHost, webMain, cIncludes, cppIncludes, false);
    }

    public static final int SCHEMA = 8;
    static final java.util.regex.Pattern INCLUDE_OPERAND = java.util.regex.Pattern.compile("<[^>\\r\\n]+>|\"[^\"\\r\\n]+\"");

    public Recipe(int schema, String library, String javaPackage, String facade, int abiMajor, String header,
                  List<Operation> operations, List<Dependency> dependencies, String abiFingerprint, String webHost, boolean webMain) {
        this(schema, library, javaPackage, facade, abiMajor, header, operations, dependencies, abiFingerprint, webHost,
                webMain, List.of("<" + header + ">"), List.of("<" + header + ">"));
    }

    public boolean usesExceptionSlot(Operation op) {
        if (schema >= 3 && op.block("C", "NATIVE") != null) return false;
        return !op.nativeName().isEmpty() || op.compiledBody() != null || op.status();
    }

    public enum Kind { CREATE, INSTANCE, STATIC, DESTROY }
    public record Ref(String library, String javaType, String cppType, List<String> enumValues, boolean nullable, String passing, List<String> enumNames) implements java.io.Serializable {
        public Ref(String library, String javaType, String cppType, List<String> enumValues, boolean nullable, String passing) {
            this(library, javaType, cppType, enumValues, nullable, passing, null);
        }
        public Ref(String library, String javaType, String cppType) { this(library, javaType, cppType, null, false, null); }
        public Ref(String library, String javaType, String cppType, List<String> enumValues, boolean nullable) {
            this(library, javaType, cppType, enumValues, nullable, null);
        }
        public boolean byValue() { return "Value".equals(passing); }
        public boolean byReference() { return "Ref".equals(passing); }
        public boolean isArray() { return javaType.endsWith("[]"); }
        public boolean rawArray() { return "Raw".equals(passing) || "ConstRaw".equals(passing); }
        public boolean inputOnly() { return "ConstRaw".equals(passing) || isObjectArray(); }
        public int elementBytes() {
            return switch (cppType) {
                case "bool", "int8_t", "uint8_t" -> 1;
                case "int16_t", "uint16_t" -> 2;
                case "int32_t", "uint32_t", "float" -> 4;
                case "int64_t", "uint64_t", "double" -> 8;
                default -> throw new IllegalArgumentException("Not a primitive element " + cppType);
            };
        }
        public boolean isObjectArray() { return isArray() && cppType.endsWith("*"); }
        public String component() { return javaType.substring(0, javaType.length() - 2); }
        public NativeType element() { return NativeType.fromJava(javaType.substring(0, javaType.length() - 2)); }
        public boolean isEnum() { return enumValues != null; }
        public String descriptor() { if (isObjectArray()) return "[L" + component().replace('.', '/') + ";"; if (isArray()) return "[" + element().descriptor; return "L"+javaType.replace('.','/')+";"; }
    }
    /** One WebIDL virtual. The IDL spellings distinguish unsigned arguments and native strings from DOMString. */
    public record CallbackType(String name, boolean constant, String passing) {}

    public record CallbackMethod(String name, boolean constant, NativeType result, Ref resultRef, List<Param> parameters,
                                 String idlResult, List<CallbackType> idlParameters) {
        public CallbackMethod {
            parameters = List.copyOf(parameters);
            idlParameters = List.copyOf(idlParameters);
            identifier(name, "Callback method");
            if (parameters.size() != idlParameters.size()) throw new IllegalArgumentException("Incomplete callback signature for " + name);
        }
        public String javaResult() { return resultRef == null ? result.java : resultRef.javaType(); }
        public String descriptor() { return methodDescriptor(parameters, result, resultRef); }
    }

    public record Callback(String javaName, String base, String implementation, List<CallbackMethod> methods) {
        public Callback {
            methods = List.copyOf(methods);
            if (methods.isEmpty()) throw new IllegalArgumentException("Empty callback " + javaName);
            identifier(base, "JSImplementation base");
            identifier(implementation, "JSImplementation");
        }
        public String name() { return javaName.substring(javaName.lastIndexOf('.') + 1); }
        public String frame() { return "JParserCallback" + name(); }
        public String frame(CallbackMethod method) { return virtual() ? frame() + "_" + method.name() : frame(); }
        public boolean virtual() { return !name().equals(base); }
        public boolean legacyIntListener() {
            var method = methods.get(0);
            return !virtual() && method.result() == NativeType.VOID && method.parameters().size() == 1
                    && method.parameters().get(0).type() == NativeType.INT && method.parameters().get(0).reference() == null;
        }
    }

    public List<Ref> enumTypes() {
        var used = operations.stream().flatMap(op -> java.util.stream.Stream.concat(java.util.stream.Stream.of(op.reference()),
                        op.parameters().stream().map(Param::reference)))
                .filter(ref -> ref != null && ref.isEnum());
        return java.util.stream.Stream.concat(enumerations.stream(), used).distinct().toList();
    }

    public List<Ref> arrayTypes() {
        return operations.stream().flatMap(op -> java.util.stream.Stream.concat(java.util.stream.Stream.of(op.reference()),
                        op.parameters().stream().map(Param::reference))).filter(ref -> ref != null && ref.isArray()).distinct().toList();
    }

    public List<Callback> callbacks() {
        return operations.stream().flatMap(op -> op.parameters().stream()).map(Param::callback)
                .filter(java.util.Objects::nonNull).distinct().toList();
    }

    public record Param(String name, NativeType type, int minBytes, Ref reference, Callback callback, boolean scoped, String count) {
        public Param(String name, NativeType type, int minBytes, Ref reference, Callback callback, boolean scoped) { this(name, type, minBytes, reference, callback, scoped, null); }
        public Param(String name, NativeType type, int minBytes, Ref reference, Callback callback) { this(name, type, minBytes, reference, callback, false); }
        public Param(String name, NativeType type, int minBytes, Ref reference) { this(name, type, minBytes, reference, null); }
        public Param(String name, NativeType type) { this(name,type,0,null); }
        public Param(String name, NativeType type, int minBytes) { this(name,type,minBytes,null); }
        public String javaType() { return callback != null ? callback.javaName() : reference == null ? type.java : reference.javaType(); }
        public String descriptor() { return callback != null ? "L" + callback.javaName().replace('.', '/') + ";" : reference == null ? type.descriptor : reference.descriptor(); }
    }
    public record Block(String target, String command, String body, String source, int line, String sha256) {
        public Block(String target,String command,String body,String source,int line) {
            this(target,command,body,source,line,RecipeIO.digest(body));
        }
    }
    public record Dependency(String library, String api, String abi, String linkage) implements java.io.Serializable {}

    public enum MemberKind { READ_FIELD, WRITE_FIELD, READ_INDEX, WRITE_INDEX, CHECKED_READ, CHECKED_WRITE, OPERATOR, METHOD, FACTORY, UPCAST }
    public record Member(MemberKind kind, String name) {}

    public record Operation(String owner, String name, String nativeName, Kind kind,
                            NativeType result, List<Param> parameters, String symbol,
                            boolean status, String source, int line, List<Block> blocks, boolean external, boolean exposed, Ref reference, String hookSuffix, Member member, String bindingName) {
        public Operation(String owner, String name, String nativeName, Kind kind, NativeType result, List<Param> parameters,
                         String symbol, boolean status, String source, int line, List<Block> blocks, boolean external,
                         boolean exposed, Ref reference, String hookSuffix, Member member) {
            this(owner, name, nativeName, kind, result, parameters, symbol, status, source, line, blocks, external, exposed, reference, hookSuffix, member, null);
        }

        Operation obfuscated(String library, boolean keepSymbol) {
            String token = RecipeIO.digest(library + "|" + symbol + "|" + key()).substring(0, 20);
            return new Operation(owner, name, nativeName, kind, result, parameters, keepSymbol ? symbol : "jp_" + token,
                    status, source, line, blocks, external, exposed, reference, hookSuffix, member, "n" + token);
        }

        public Operation(String owner, String name, String nativeName, Kind kind, NativeType result, List<Param> parameters,
                         String symbol, boolean status, String source, int line, List<Block> blocks, boolean external,
                         boolean exposed, Ref reference) {
            this(owner, name, nativeName, kind, result, parameters, symbol, status, source, line, blocks, external, exposed, reference, null, null);
        }
        /** Raw primitive inputs accept arrays or a little-endian ByteBuffer slice over the same ABI. */
        public List<Operation> publicForms() {
            if (parameters.stream().noneMatch(p -> p.reference() != null && p.reference().rawArray() && !p.reference().isObjectArray()))
                return List.of(this);
            var buffers = parameters.stream().map(p -> {
                var ref = p.reference();
                if (ref == null || !ref.rawArray() || ref.isObjectArray()) return p;
                var view = new Ref(ref.library(), NativeType.BUFFER.java, ref.cppType(), null, false, ref.passing());
                return new Param(p.name(), p.type(), p.minBytes(), view, p.callback(), p.scoped(), p.count());
            }).toList();
            return List.of(this, new Operation(owner, name, nativeName, kind, result, buffers, symbol, status, source, line,
                    blocks, external, exposed, reference, hookSuffix, member, bindingName));
        }

        public NativeType wireResult() {
            if (kind == Kind.CREATE) return NativeType.HANDLE;
            return status ? NativeType.INT : result.wire();
        }
        public boolean registersListener() { return parameters.stream().anyMatch(p -> p.type() == NativeType.LISTENER && !p.scoped()); }
        public boolean takesListener() { return parameters.stream().anyMatch(p -> p.type() == NativeType.LISTENER); }

        public Block compiledBody() {
            var c = block("C", "NATIVE");
            return c != null ? c : block("CPP", "NATIVE");
        }

        public boolean exportsSymbol() {
            return external || !nativeName.isEmpty() || compiledBody() != null;
        }

        public Block webBody() {
            var js = block("JS", "NATIVE");
            return js != null ? js : block("TEAVM", "NATIVE");
        }

        public boolean definesFfmExport() {
            var ffm = block("FFM","NATIVE");
            if (ffm == null || !ffm.body().stripLeading().startsWith("extern \"C\"")) return false;
            String signature = ffm.body().split("\\{",2)[0];
            if (!java.util.regex.Pattern.compile("\\b"+java.util.regex.Pattern.quote(symbol)+"\\s*\\(").matcher(signature).find()) {
                throw new IllegalArgumentException(ffm.source()+":"+ffm.line()+": expected FFM export "+symbol+" for "+key());
            }
            return true;
        }

        public String ffmSymbol() {
            return block("FFM","NATIVE") == null || definesFfmExport() ? symbol : "jp_ffm_"+symbol;
        }

        public List<Param> wireParameters() {
            var all = new java.util.ArrayList<Param>();
            if (kind == Kind.INSTANCE || kind == Kind.DESTROY) all.add(new Param("self", NativeType.HANDLE));
            for (var p : parameters) all.add(new Param(p.name(),p.type().wire()));
            return List.copyOf(all);
        }

        public String descriptor() {
            return methodDescriptor(parameters, result, reference);
        }
        public String javaResult() { return reference == null ? result.java : reference.javaType(); }

        public String key() { return owner + "." + name + descriptor(); }

        public String hook() {
            if (bindingName != null) return bindingName;
            return "n" + title(owner) + title(name) + (hookSuffix == null ? "" : hookSuffix);
        }

        public String cParams() {
            var args = wireParameters().stream().map(p -> p.type().c + " " + p.name()).toList();
            return args.isEmpty() ? "void" : String.join(", ", args);
        }

        public String args() {
            return wireParameters().stream().map(Param::name).collect(Collectors.joining(", "));
        }

        public Block block(String target, String command) {
            return blocks.stream().filter(b -> b.target().equals(target) && b.command().equals(command))
                    .findFirst().orElse(null);
        }
    }

    static String methodDescriptor(List<Param> parameters, NativeType result, Ref reference) {
        String arguments = parameters.stream().map(Param::descriptor).collect(Collectors.joining());
        return "(" + arguments + ")" + (reference == null ? result.descriptor : reference.descriptor());
    }

    public static String title(String value) {
        return value.substring(0, 1).toUpperCase(Locale.ROOT) + value.substring(1);
    }

    public static String identifier(String value, String context) {
        if (value == null || !SourceVersion.isIdentifier(value) || SourceVersion.isKeyword(value)
                || !value.matches("[A-Za-z_][A-Za-z0-9_]*")) {
            throw new IllegalArgumentException("Invalid identifier '" + value + "' in " + context);
        }
        return value;
    }

    public String prefix() { return schema >= 5 && facade.equalsIgnoreCase(library) ? facade : title(library); }
    public String ownerPackage(String name) {
        var pkg = settings == null ? null : settings.packages().get(name);
        return pkg == null ? javaPackage : javaPackage + "." + pkg;
    }


    public boolean splitPackages() {
        return settings != null && !settings.packages().isEmpty();
    }

    public String bindingPackage() {
        return obfuscateBindings ? "n.p" + RecipeIO.digest(javaPackage + "|" + library).substring(0, 16) : javaPackage + ".natives";
    }
    public String bindingClass() {
        return obfuscateBindings ? "N" + RecipeIO.digest(library + "|" + javaPackage).substring(0, 16) : prefix() + "Natives";
    }
    public String bindingType() { return bindingPackage() + "." + bindingClass(); }
    public String abiHeader() { return library + "/abi.h"; }
    public boolean usesBytes() {
        return operations.stream().anyMatch(o -> o.result().usesBytes() || o.parameters().stream().anyMatch(p -> p.type().usesBytes()));
    }
    public String bytesPrefix() { return "jp_" + library + "_v" + abiMajor + "_bytes_"; }
    public boolean usesListeners() { return operations.stream().anyMatch(Operation::takesListener); }
    public String listenerPrefix() { return "jp_" + library + "_v" + abiMajor + "_listener_"; }
    public String fingerprintSymbol() { return "jp_" + library + "_v" + abiMajor + "_fingerprint"; }
    public Operation exceptionStatus() {
        return new Operation("JParser"+prefix(),"takeError","",Kind.STATIC,NativeType.INT,List.of(),
            "jp_"+library+"_v"+abiMajor+"_take_error",false,"<C facade>",1,List.of(),true,false,null);
    }
    public Operation memoryOperation() {
        return new Operation("JParser" + prefix(), "memory", "", Kind.STATIC, NativeType.LONG,
                List.of(new Param("command", NativeType.INT), new Param("address", NativeType.LONG),
                        new Param("value", NativeType.LONG)),
                "jp_" + library + "_v" + abiMajor + "_memory_v1", false, "<native memory>", 1, List.of(), true, false, null);
    }

    public List<Operation> targetOperations() {
        var all = new java.util.ArrayList<>(operations);
        all.add(exceptionStatus());
        if (schema >= 8) all.add(memoryOperation());
        return List.copyOf(all);
    }
    public List<Operation> bufferProducers() {
        return operations.stream().filter(op -> {
            var binding = BufferBinding.of(op);
            return binding != null && binding.producer();
        }).toList();
    }

    public String callbackMethodName(CallbackMethod method) {
        return settings == null ? method.name() : settings.methodNames().getOrDefault(method.name(), method.name());
    }

    public String apiFingerprint() {
        String members = operations.stream().filter(Operation::exposed).flatMap(o -> o.publicForms().stream()).map(o -> o.kind()+":"+o.key()+":"+o.status())
                .sorted().collect(Collectors.joining("\n"));
        if (schema >= 8) members += "\nshared-memory-v1\nnative-object-v2";
        for (var op : operations) for (var block : op.blocks())
            if (block.target().equals("JPARSER")) members += "\n" + op.key() + block.body();
        for (var type : enumerations) members += "\nnative-enum-custom:" + type.javaType() + type.enumNames();
        for (var op : operations) if (op.member() != null && op.member().kind() == MemberKind.UPCAST) members += "\n" + op.owner() + " extends " + op.member().name();
        for (var callback : callbacks()) {
            for (var method : callback.methods()) {
                members += "\n" + callback.javaName() + (schema < 7 ? "" : "." + callbackMethodName(method)) + method.descriptor();
            }
        }
        if (settings != null) {
            if (splitPackages()) members += "\npackages:" + settings.packages();
            if (!settings.ownership().isEmpty()) members += "\nownership:" + settings.ownership();
        }
        return RecipeIO.digest(javaPackage+"."+facade+"\n"+members);
    }
    public Operation upcast(String owner) {
        return operations.stream().filter(op -> op.owner().equals(owner) && op.member() != null
                && op.member().kind() == MemberKind.UPCAST).findFirst().orElse(null);
    }

    public boolean isBase(String owner) {
        return operations.stream().anyMatch(op -> op.member() != null && op.member().kind() == MemberKind.UPCAST
                && op.member().name().equals(owner));
    }

    public List<String> owners() { return operations.stream().map(Operation::owner).distinct().toList(); }
    public List<Operation> forOwner(String owner) { return operations.stream().filter(o -> o.owner().equals(owner)).toList(); }
}
