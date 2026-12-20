package com.github.xpenatan.jparser.generator;

import com.github.xpenatan.jparser.model.*;
import static com.github.xpenatan.jparser.model.Recipe.*;
import static com.github.xpenatan.jparser.generator.Sources.*;
import java.util.ArrayList;
import java.util.List;

public final class ByteTransfers {
    public static List<String> symbols(Recipe r) {
        return List.of("create","data","size","free").stream().map(s -> r.bytesPrefix()+s).toList();
    }

    static String header(Recipe r, String api) {
        String p = r.bytesPrefix();
        return api+" uint64_t "+p+"create(int32_t size);\n"+api+" uint8_t* "+p+"data(uint64_t handle);\n"
                +api+" int32_t "+p+"size(uint64_t handle);\n"+api+" void "+p+"free(uint64_t handle);\n";
    }

    static String cpp(Recipe r) {
        return """
                #include <vector>
                #include <string>
                #include <string_view>
                #include <limits>
                #include <stdexcept>

                namespace {
                using bytes = std::vector<uint8_t>;
                bytes& jp_bytes(uint64_t handle) { return *reinterpret_cast<bytes*>(static_cast<uintptr_t>(handle)); }
                // Own the UTF-8 bytes through the native call. A std::string parameter keeps
                // the explicit length; a Binder char* parameter sees a terminated buffer.
                struct jp_string_argument final : std::string {
                    using std::string::string;
                    operator char*() && { return data(); }
                };
                jp_string_argument jp_string(uint64_t handle) {
                    const auto& value = jp_bytes(handle);
                    return jp_string_argument(value.begin(), value.end());
                }
                template<class T> uint64_t jp_save_bytes(const T& value) {
                    if (value.size() > static_cast<size_t>(INT32_MAX)) return 0;
                    return reinterpret_cast<uintptr_t>(new bytes(value.begin(),value.end()));
                }
                uint64_t jp_save_string(std::string_view value) { return jp_save_bytes(value); }
                uint64_t jp_save_string(const char* value) {
                    return value ? jp_save_string(std::string_view(value)) : 0;
                }
                }
                extern "C" uint64_t @create(int32_t size) {
                    if (size < 0) return 0;
                    try { return reinterpret_cast<uintptr_t>(new bytes(static_cast<size_t>(size))); }
                    catch (...) { return 0; }
                }
                extern "C" uint8_t* @data(uint64_t handle) { return jp_bytes(handle).data(); }
                extern "C" int32_t @size(uint64_t handle) { return static_cast<int32_t>(jp_bytes(handle).size()); }
                extern "C" void @free(uint64_t handle) { delete reinterpret_cast<bytes*>(static_cast<uintptr_t>(handle)); }

                """.replace("@",r.bytesPrefix());
    }

    static String publicBody(Recipe r,Operation op, String owner) {
        return publicBody(r, op, owner, false);
    }

    static String publicBody(Recipe r, Operation op, String owner, boolean ffm) {
        var scoped = op.parameters().stream().filter(Param::scoped).toList();
        String call = callBody(r, op, owner, ffm);
        if (scoped.isEmpty()) return call;
        var source = new StringBuilder();
        for (var p : scoped) source.append("long __jpScoped").append(p.name()).append(" = 0;\n");
        source.append("try {\n");
        for (var p : scoped) {
            String slot = "__jpScoped" + p.name();
            source.append("    if (").append(p.name()).append(" != null) {\n")
                    .append("        ").append(slot).append(" = "+r.bindingClass()+".retainListener(").append(ListenerSupport.dispatch(p)).append(");\n")
                    .append("        if (").append(slot).append(" == 0) throw new com.github.xpenatan.jparser.api.JParserException(\"Native callback allocation failed\");\n    }\n");
        }
        source.append(indent(call, 4)).append("} finally {\n");
        for (var p : scoped) {
            String slot = "__jpScoped" + p.name();
            source.append("    if (").append(slot).append(" != 0) "+r.bindingClass()+".releaseListener(").append(slot).append(");\n");
        }
        return source.append("}\n").toString();
    }

    private static String callBody(Recipe r, Operation op, String owner, boolean ffm) {
        var policy = ffm ? r.ffmCall(op) : null;
        var input = op.parameters().stream().filter(p -> p.type().usesBytes() && (policy == null || !policy.address(p.name()))).toList();
        boolean cString = policy != null && policy.maxBytes() > 0;
        boolean byteResult = op.result().usesBytes() && !cString;
        StringBuilder code = new StringBuilder();
        var arguments = new ArrayList<String>();
        for (var p : op.wireParameters()) arguments.add(p.name());
        for (var p : op.parameters()) {
            if (p.scoped()) arguments.set(arguments.indexOf(p.name()), "__jpScoped" + p.name());
            if (p.reference() != null && p.reference().rawArray()) {
                var ref = p.reference();
                String length = p.name() + ".length";
                if (!ref.isArray()) {
                    int width = ref.elementBytes();
                    length = p.name() + ".remaining() / " + width;
                    if (width > 1) {
                        code.append("if (").append(p.name()).append(".position() % ").append(width)
                                .append(" != 0 || ").append(p.name()).append(".remaining() % ").append(width)
                                .append(" != 0) throw new com.github.xpenatan.jparser.api.JParserException(\"Unaligned buffer: ").append(p.name()).append("\");\n");
                    }
                }
                if (p.count() != null) {
                    code.append("if (").append(p.count()).append(" < 0 || ").append(p.count()).append(" > ").append(length)
                            .append(") throw new com.github.xpenatan.jparser.api.JParserException(\"Invalid element count: ").append(p.name()).append("\");\n");
                }
                continue;
            }
            if (p.reference() == null || p.reference().isArray()) continue;
            String type = p.reference().cppType();
            String accessor = r.isBase(type) ? "native_getAddressAs" + type : "native_getAddressLong";
            String value = p.reference().isEnum() ? p.name() + ".getValue()" : p.name() + "." + accessor + "("+r.bindingClass()+".native_target())";
            if (p.reference().nullable()) value = "(" + p.name() + " == null ? 0L : " + value + ")";
            arguments.set(arguments.indexOf(p.name()), value);
        }
        for (var p : input) {
            arguments.set(arguments.indexOf(p.name()),"__jp"+p.name());
            if (p.reference() != null && p.reference().isArray()) {
                if (p.minBytes() != 0) throw new IllegalArgumentException("MinBytes requires ByteBuffer");
            } else if (p.type()==NativeType.BUFFER && (p.reference() == null || !p.reference().inputOnly())) {
                code.append("if (").append(p.name()).append(".isReadOnly() || ").append(p.name()).append(".remaining() < ").append(p.minBytes())
                    .append(") throw new com.github.xpenatan.jparser.api.JParserException(\"Invalid writable slice: ").append(p.name()).append("\");\n");
            }
            code.append("long __jp").append(p.name()).append(" = 0;\n");
        }
        if (byteResult) code.append("long __jpResult = 0;\n");
        boolean cleanup = !input.isEmpty() || byteResult;
        StringBuilder body = new StringBuilder();
        for (var p : input) {
            String bytes = p.name()+".getBytes(java.nio.charset.StandardCharsets.UTF_8)";
            if (p.reference() != null && p.reference().isArray()) {
                bytes = "JParserArrays.encode(" + p.name() + (p.reference().isObjectArray() ? ", "+r.bindingClass()+".native_target()" : "") + ")";
            } else if (p.type()==NativeType.BUFFER) {
                bytes = "__jpBytes"+p.name();
                body.append("byte[] ").append(bytes).append(" = new byte[").append(p.name()).append(".remaining()];\n")
                    .append("for (int i = 0; i < ").append(bytes).append(".length; i++) ").append(bytes).append("[i] = ")
                    .append(p.name()).append(".get(").append(p.name()).append(".position()+i);\n");
            }
            boolean owned = r.ownedString(op, p.name());
            String space = owned ? "    " : "";
            if (owned) {
                body.append("if ("+p.name()+" != null) {\n")
                    .append("    if ("+p.name()+".indexOf(0) >= 0) throw new com.github.xpenatan.jparser.api.JParserException(\"NUL in owned string\");\n");
            }
            body.append(space).append("__jp").append(p.name()).append(" = "+r.bindingClass()+".copyBytesIn(").append(bytes).append(");\n")
                .append(space).append("if (__jp").append(p.name()).append(" == 0) throw new com.github.xpenatan.jparser.api.JParserException(\"Native byte allocation failed\");\n");
            if (owned) body.append("}\n");
        }
        String call = ""+r.bindingClass()+"."+op.hook()+"("+String.join(", ",arguments)+")";
        if (op.kind()==Kind.CREATE) body.append("long __jpHandle = "+call+";\n");
        else if (op.status()) body.append("int __jpStatus = "+call+";\n");
        else if (byteResult) body.append("__jpResult = "+call+";\nif (__jpResult == 0) throw new com.github.xpenatan.jparser.api.JParserException(\"Native byte result failed\");\n");
        else if (op.result()==NativeType.REFERENCE) body.append("long __jpValue = "+call+";\n");
        else if (op.result()==NativeType.VOID) body.append(call+";\n");
        else body.append(op.result().java+" __jpValue = "+call+";\n");
        var errors = new ArrayList<String>();
        if (r.usesExceptionSlot(op) || ffm && op.block("FFM","NATIVE") != null) errors.add(""+r.bindingClass()+"."+r.exceptionStatus().hook()+"() != 0");
        if (op.status()) errors.add("__jpStatus != 0");
        if (!errors.isEmpty()) {
            String failed = String.join(" || ", errors);
            body.append("if ("+failed+") throw new com.github.xpenatan.jparser.api.JParserException(\""+op.owner()+"."+op.name()+" failed\");\n");
        }
        for (var p : input) if (p.type()==NativeType.BUFFER) {
            if (p.reference() != null && p.reference().inputOnly()) continue;
            if (p.reference() != null && p.reference().isArray()) {
                body.append("JParserArrays.copy("+r.bindingClass()+".copyBytesOut(__jp").append(p.name()).append("), ").append(p.name()).append(");\n");
                continue;
            }
            String bytes = "__jpBytes"+p.name();
            body.append(bytes+" = "+r.bindingClass()+".copyBytesOut(__jp"+p.name()+");\nif ("+bytes+".length != "+p.name()+".remaining()) throw new com.github.xpenatan.jparser.api.JParserException(\"Native slice changed length\");\n")
                .append("for (int i = 0; i < "+bytes+".length; i++) "+p.name()+".put("+p.name()+".position()+i, "+bytes+"[i]);\n");
        }
        if (op.kind()==Kind.CREATE) body.append("return new "+owner+"(__jpHandle, true);\n");
        else if (op.result()==NativeType.REFERENCE) body.append("return " + (op.reference().nullable() ? "__jpValue == 0 ? null : " : "") + "new "+op.javaResult()+"(__jpValue, " + op.reference().byValue() + ");\n");
        else if (cString) body.append("return __jpValue;\n");
        else if (op.result()==NativeType.STRING) body.append("return new String("+r.bindingClass()+".copyBytesOut(__jpResult), java.nio.charset.StandardCharsets.UTF_8);\n");
        else if (op.reference() != null && op.reference().isArray()) body.append("return JParserArrays.decode" + Recipe.title(op.reference().element().java) + "("+r.bindingClass()+".copyBytesOut(__jpResult));\n");
        else if (op.result()==NativeType.BUFFER) body.append("return java.nio.ByteBuffer.wrap("+r.bindingClass()+".copyBytesOut(__jpResult));\n");
        else if (op.reference() != null && op.reference().isEnum()) body.append("return " + op.javaResult() + ".fromValue(__jpValue);\n");
        else if (op.result()!=NativeType.VOID) body.append("return __jpValue;\n");
        if (!cleanup) return body.toString();
        code.append("try {\n").append(indent(body.toString(),4)).append("} finally {\n");
        if (byteResult) code.append("    if (__jpResult != 0) "+r.bindingClass()+".freeBytes(__jpResult);\n");
        for (var p : input) code.append("    if (__jp"+p.name()+" != 0) "+r.bindingClass()+".freeBytes(__jp"+p.name()+");\n");
        return code.append("}\n").toString();
    }

    private ByteTransfers() {}
}
