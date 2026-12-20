package com.github.xpenatan.jparser.generator;

import com.github.xpenatan.jparser.model.*;
import static com.github.xpenatan.jparser.model.Recipe.*;
import static com.github.xpenatan.jparser.generator.Sources.*;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;

final class CFacade {
    void generate(Recipe r, Path root) throws IOException {
        String macro = "JP_" + r.library().toUpperCase(Locale.ROOT) + "_API";
        String identity = "JP_" + r.library().toUpperCase(Locale.ROOT) + "_ABI";
        String version = "jp_" + r.library() + "_v" + r.abiMajor() + "_fingerprint";
        StringBuilder header = new StringBuilder("#pragma once\n#include <stdint.h>\n\n")
                .append("#define ").append(identity).append("_MAJOR ").append(r.abiMajor()).append('\n')
                .append("#define ").append(identity).append("_FINGERPRINT ").append(literal(r.abiFingerprint())).append('\n')
                .append("#define ").append(identity).append("_QUERY ").append(version).append("\n\n")
                .append("#if defined(_WIN32) && defined(").append(macro).append("_EXPORTS)\n#define ").append(macro)
                .append(" __declspec(dllexport)\n#elif defined(__GNUC__)\n#define ").append(macro)
                .append(" __attribute__((visibility(\"default\")))\n#else\n#define ").append(macro).append("\n#endif\n")
                .append("#ifdef __cplusplus\nextern \"C\" {\n#endif\n")
                .append(macro).append(" const char *").append(version).append("(void);\n");
        String abiInclude = "#include <" + r.abiHeader() + ">\n";
        StringBuilder cpp = new StringBuilder(abiInclude);
        StringBuilder c = new StringBuilder(abiInclude);
        if (r.schema() >= 4) {
            for (String include : r.cIncludes()) c.append("#include ").append(include).append('\n');
            for (String include : r.cppIncludes()) cpp.append("#include ").append(include).append('\n');
        } else {
            cpp.append("#include <").append(r.header()).append(">\n");
        }
        r.prefixes().forEach((name, prefix) -> cpp.append("using ").append(name).append(" = ").append(prefix).append(name).append(";\n"));
        if (r.settings() != null && !r.settings().helpers().isEmpty()) {
            var path = r.library() + "/helpers.hpp";
            write(root.resolve("include").resolve(path), HelperSource.cpp(r));
            cpp.append("#include <" + path + ">\n");
            for (var helper : r.settings().helpers()) cpp.append("using jp_" + r.library() + "_helpers::" + helper + ";\n");
        }
        c.append('\n');
        cpp.append("#include <cstdint>\n#include <exception>\n#include <iterator>\n#include <stdexcept>\n");
        if (r.settings() != null && !r.settings().ownedStrings().isEmpty()) {
            cpp.append("#include <memory>\n#include <algorithm>\n");
        }
        boolean hasC = false;
        StringBuilder checks = new StringBuilder();
        if (!r.dependencies().isEmpty()) cpp.append("#include <string_view>\n#include <cstdio>\n");
        for (var dependency : r.dependencies()) {
            String required = "JP_"+dependency.library().toUpperCase(Locale.ROOT)+"_ABI";
            cpp.append("#include <").append(dependency.library()).append("/abi.h>\n");
            String contract = dependency.abi().matches("[0-9]+") ? required+"_MAJOR == "+dependency.abi()
                    : "std::string_view("+required+"_FINGERPRINT) == "+literal(dependency.abi());
            cpp.append("static_assert(").append(contract).append(", ").append(literal(r.library()+" requires "+dependency.library()+" ABI "+dependency.abi())).append(");\n");
            String problem = "dependency "+dependency.library()+" ABI mismatch";
            String local = "loaded_"+dependency.library();
            checks.append("    const char *").append(local).append(" = ").append(required).append("_QUERY();\n")
                    .append("    if (!").append(local).append(" || std::string_view(").append(local).append(") != ").append(required).append("_FINGERPRINT) {\n")
                    .append("        std::fprintf(stderr, ").append(literal(r.library()+" requires "+dependency.library()+" ABI %s, loaded %s\n"))
                    .append(", ").append(required).append("_FINGERPRINT, ").append(local).append(" ? ").append(local).append(" : \"null\");\n")
                    .append("        static const char mismatch[65] = ").append(literal(problem.substring(0,Math.min(64,problem.length()))))
                    .append(";\n        return mismatch;\n    }\n");
        }
        cpp.append("\nextern \"C\" const char *").append(version).append("(void) {\n").append(checks)
                .append("    return ").append(identity).append("_FINGERPRINT;\n}\n\n");
        var status = r.exceptionStatus();
        header.append(macro+" "+prototype(status,status.symbol())+";\n");
        cpp.append("namespace { thread_local int32_t jp_error = 0; }\n")
                .append("extern \"C\" "+prototype(status,status.symbol())+" { int32_t code = jp_error; jp_error = 0; return code; }\n\n");
        if (r.operations().stream().anyMatch(op -> op.block("FFM", "NATIVE") != null))
            cpp.append("void jp_" + r.library() + "_ffm_error(int code) { jp_error = code; }\n");
        if (r.usesBytes()) {
            header.append(ByteTransfers.header(r,macro));
            cpp.append(ByteTransfers.cpp(r));
        }
        if (!r.arrayTypes().isEmpty()) cpp.append(PrimitiveArrays.nativeHelpers());
        for (var enumeration : r.enumTypes()) cpp.append(EnumBindings.nativeMapping(enumeration));
        if (r.usesListeners()) {
            header.append(ListenerSupport.header(r,macro));
            cpp.append(ListenerSupport.cpp(r));
            for (var callback : r.callbacks()) cpp.append(CallbackFrames.nativeFrame(callback));
        }
        for (var op : r.operations()) {
            var policy = r.ffmCall(op);
            if (policy != null && policy.alternate() && op.block("FFM","NATIVE") == null) {
                var proto = Sources.ffmPrototype(r, op);
                header.append(macro).append(" ").append(proto).append(";\n");
                String ffmBody = policy.transfer() ? upstreamBody(r, op, policy)
                        : returned(op.wireResult(), op.symbol() + "(" + op.args() + ")");
                cpp.append("extern \"C\" ").append(proto).append(" {\n    jp_error = 0;\n    try {\n")
                   .append(indent(ffmBody, 8)).append("    } catch (...) {\n        jp_error = 1; ")
                   .append(op.wireResult()==NativeType.VOID ? "return;" : "return 0;").append("\n    }\n}\n");
            }
            if (!mapped(op)) continue;
            String prototype = prototype(op,op.symbol());
            if (policy != null && policy.alternate() && !op.external()) {
                header.append("#if defined(JP_FFM_ONLY)\n#if defined(__GNUC__)\n__attribute__((visibility(\"hidden\")))\n#endif\n#else\n")
                      .append(macro).append("\n#endif\n").append(prototype).append(";\n");
            } else header.append(macro).append(" ").append(prototype).append(";\n");
            var custom = op.compiledBody();
            if (op.external() && custom == null) continue;
            if (custom != null && custom.target().equals("C")) {
                hasC = true;
                String body = custom.body();
                if (r.schema() == 3) body = emitLegacyMethodIncludes(c, body);
                c.append(prototype).append(" {\n");
                if (r.usesExceptionSlot(op)) c.append("    (void)").append(status.symbol()).append("();\n");
                c.append(indent(body, 4)).append("}\n\n");
                continue;
            }
            String body = custom != null ? custom.body() : upstreamBody(r, op, null);
            // Keep C++ exceptions behind the C ABI and let the caller retrieve this thread's failure.
            String failure = "jp_error = 1; " + (op.wireResult()==NativeType.VOID ? "return;" : op.status() ? "return -1;" : "return 0;");
            cpp.append("extern \"C\" ").append(prototype).append(" {\n    jp_error = 0;\n    try {\n").append(indent(body,8))
                    .append("    } catch (...) {\n        ").append(failure).append("\n    }\n}\n\n");
        }
        header.append("#ifdef __cplusplus\n}\n#endif\n");
        write(root.resolve("include").resolve(r.abiHeader()),header.toString());
        write(root.resolve("src").resolve(r.library()+".cpp"),cpp.toString());
        Path cSource = root.resolve("src").resolve(r.library() + "_bindings.c");
        if (hasC) {
            write(cSource, c.toString());
        } else {
            java.nio.file.Files.deleteIfExists(cSource);
        }
        var exports = new StringBuilder("EXPORTS\n    ").append(version).append("\n");
        exports.append("    ").append(status.symbol()).append("\n");
        if (r.usesBytes()) ByteTransfers.symbols(r).forEach(s -> exports.append("    ").append(s).append("\n"));
        if (r.usesListeners()) ListenerSupport.symbols(r).forEach(s -> exports.append("    ").append(s).append("\n"));
        var ffmExports = new StringBuilder(exports);
        for (var op : r.operations()) {
            if (mapped(op)) exports.append("    ").append(op.symbol()).append("\n");
            if (mapped(op) || op.block("FFM", "NATIVE") != null)
                ffmExports.append("    ").append(r.ffmSymbol(op)).append("\n");
            if (op.block("FFM", "NATIVE") == null && !r.ffmSymbol(op).equals(op.symbol()))
                exports.append("    ").append(r.ffmSymbol(op)).append("\n");
        }
        if (!ffmExports.toString().contentEquals(exports)) {
            write(root.resolve("src").resolve(r.library()+"_ffm.def"),ffmExports.toString());
            var combined = new StringBuilder(exports);
            for (var op : r.operations()) if (op.block("FFM","NATIVE") != null)
                combined.append("    ").append(r.ffmSymbol(op)).append("\n");
            write(root.resolve("src").resolve(r.library()+"_combined.def"),combined.toString());
        }
        write(root.resolve("src").resolve(r.library()+".def"),exports.toString());
    }

    // Schema 3 recipes stored file-scope includes at the beginning of a method body.
    private static String emitLegacyMethodIncludes(StringBuilder c, String body) {
        var lines = body.lines().toList();
        int firstStatement = 0;
        while (firstStatement < lines.size()) {
            String line = lines.get(firstStatement).strip();
            if (!line.isEmpty() && !line.matches("#\\s*include\\s*[<\"].*")) break;
            c.append(lines.get(firstStatement++)).append('\n');
        }
        return String.join("\n", lines.subList(firstStatement, lines.size()));
    }

    private static String upstreamBody(Recipe recipe, Operation op, GenerationSettings.Call policy) {
        String object = "reinterpret_cast<" + op.owner() + "*>(static_cast<uintptr_t>(self))";
        var arguments = op.parameters().stream().map(p -> switch (p.type()) {
            case STRING -> recipe.ownedString(op, p.name()) ? "__owned_" + p.name() + ".release()"
                    : policy != null && policy.strings().contains(p.name()) ? p.name() : "jp_string("+p.name()+")";
            case BUFFER -> {
                if (policy != null && policy.direct().contains(p.name())) yield p.name() + ", " + p.name() + "_size";
                if (p.reference() == null || !p.reference().isArray()) yield "jp_bytes(" + p.name() + ")";
                String array = "__array_" + p.name();
                if (!p.reference().rawArray()) yield array;
                yield array + (p.reference().cppType().equals("bool") ? ".get()" : ".data()");
            }
            case LISTENER -> (p.callback() == null ? "jp_listener" : p.callback().frame() + "::bind") + "(" + p.name() + ")";
            case POINTER -> "reinterpret_cast<void*>(static_cast<uintptr_t>(" + p.name() + "))";
            case REFERENCE -> (p.reference().passing() == null ? "" : "*") + "reinterpret_cast<"+p.reference().cppType()+"*>(static_cast<uintptr_t>("+p.name()+"))";
            default -> p.reference() != null && p.reference().isEnum() ? "jp_enum_" + p.reference().cppType() + "::fromWire(" + p.name() + ")" : p.name();
        }).toList();
        String args = String.join(", ", arguments);
        var arrays = op.parameters().stream().filter(p -> p.reference() != null && p.reference().isArray()).toList();
        String resultBody = switch (op.kind()) {
            case CREATE -> {
                String create = op.member() == null ? "new " + op.owner() : op.owner() + "::" + op.member().name();
                yield "return reinterpret_cast<uintptr_t>(" + create + "(" + args + "));";
            }
            case DESTROY -> "delete " + object + ";";
            case INSTANCE, STATIC -> {
                String call = (op.kind()==Kind.INSTANCE ? object+"->" : op.owner()+"::")+op.nativeName()+"("+args+")";
                if (op.member() != null) {
                    var member = op.member();
                    String access = op.kind() == Kind.INSTANCE ? object + "->" : op.owner() + "::";
                    call = switch (member.kind()) {
                        case FACTORY -> throw new IllegalStateException("A factory requires a create operation");
                        case UPCAST -> "static_cast<" + member.name() + "*>(" + object + ")";
                        case METHOD -> access + member.name() + "(" + args + ")";
                        case READ_FIELD -> access + member.name();
                        case WRITE_FIELD -> access + member.name() + " = " + args;
                        case READ_INDEX, CHECKED_READ -> access + member.name() + "[index]";
                        case WRITE_INDEX, CHECKED_WRITE -> access + member.name() + "[index] = " + arguments.get(1);
                        case OPERATOR -> object + "->operator" + member.name() + "(" + args + ")";
                    };
                }
                if (op.result() == NativeType.REFERENCE && op.reference().byValue()) call = "new " + op.reference().cppType() + "(" + call + ")";
                if (op.result() == NativeType.REFERENCE && op.reference().byReference()) call = "&(" + call + ")";
                if (op.result()==NativeType.REFERENCE || op.result()==NativeType.POINTER) call = "reinterpret_cast<uintptr_t>("+call+")";
                if (op.reference() != null && op.reference().isEnum()) call = "jp_enum_" + op.reference().cppType() + "::toWire(" + call + ")";
                if (op.reference() != null && op.reference().isArray()) call = "jp_pack_array(" + call + ")";
                else if (policy != null && policy.maxBytes() > 0) { /* borrowed const char* */ }
                else if (op.result() == NativeType.STRING) call = "jp_save_string(" + call + ")";
                else if (op.result().usesBytes()) call = "jp_save_bytes(" + call + ")";
                String body = returned(op.wireResult(),call);
                if (op.member() != null && (op.member().kind() == MemberKind.CHECKED_READ || op.member().kind() == MemberKind.CHECKED_WRITE)) {
                    String receiver = op.kind() == Kind.INSTANCE ? object + "->" : op.owner() + "::";
                    String array = receiver + op.member().name();
                    body = "if (index < 0 || static_cast<size_t>(index) >= std::size(" + array + ")) throw std::out_of_range(\"array index\");\n" + body;
                }
                yield body;
            }
        };
        var prepare = new StringBuilder();
        for (var p : op.parameters()) {
            if (recipe.ownedString(op, p.name())) {
                prepare.append("""
                        std::unique_ptr<char[]> __owned_@;
                        if (@) {
                            const auto& input = jp_bytes(@);
                            __owned_@ = std::make_unique<char[]>(input.size() + 1);
                            std::copy(input.begin(), input.end(), __owned_@.get());
                        }
                        """.replace("@", p.name()));
            }
        }
        if (arrays.isEmpty()) return prepare + resultBody;
        var body = new StringBuilder();
        body.append(prepare);
        for (var p : arrays) {
            var ref = p.reference();
            String type = ref.cppType();
            if (ref.isObjectArray() && "ConstRaw".equals(ref.passing())) type = "const " + type;
            String reader = ref.isObjectArray() ? "jp_read_pointers<" + type + ">" : "jp_read_array<" + type + ">";
            if (ref.rawArray() && type.equals("bool")) reader = "jp_read_bools";
            if (p.count() != null) {
                String width = ref.isObjectArray() ? "sizeof(uint64_t)" : "sizeof(" + type + ")";
                body.append("if (").append(p.count()).append(" < 0 || static_cast<size_t>(").append(p.count())
                        .append(") > jp_bytes(").append(p.name()).append(").size() / ").append(width)
                        .append(") throw std::out_of_range(\"Invalid array count\");\n");
            }
            body.append("auto __array_").append(p.name()).append(" = ").append(reader).append("(").append(p.name()).append(");\n");
        }
        boolean returns = op.wireResult() != NativeType.VOID;
        if (returns) body.append("auto __result = ").append(resultBody.substring("return ".length()));
        else body.append(resultBody);
        body.append(prepare);
        for (var p : arrays) {
            if (p.reference().inputOnly()) continue;
            String copy = p.reference().rawArray() && p.reference().cppType().equals("bool") ? "jp_copy_bools" : "jp_copy_array";
            body.append("\n").append(copy).append("(").append(p.name()).append(", __array_").append(p.name()).append(");");
        }
        if (returns) body.append("\nreturn __result;");
        return body.toString();
    }
}
