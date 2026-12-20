package com.github.xpenatan.jparser.generator;

import com.github.xpenatan.jparser.model.NativeType;
import com.github.xpenatan.jparser.model.Recipe;
import com.github.xpenatan.jparser.model.Recipe.Callback;
import com.github.xpenatan.jparser.model.Recipe.CallbackMethod;
import com.github.xpenatan.jparser.model.Recipe.Param;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;

import static com.github.xpenatan.jparser.generator.Sources.*;

/** One listener per implementation, with a scoped, typed stack frame for each method. */
final class CallbackFrames {
    private static String cppType(NativeType type, Recipe.Ref ref, String spelling) {
        if (ref != null && ref.isArray()) return "std::vector<" + ref.cppType() + ">";
        if (ref != null && ref.isEnum()) return ref.cppType();
        return switch (type) {
            case STRING -> "std::string";
            case BUFFER -> "std::vector<uint8_t>";
            case POINTER -> "void*";
            case REFERENCE -> ref.cppType() + (ref.byValue() ? "" : ref.byReference() ? "&" : "*");
            case BOOL -> "bool";
            case BYTE -> spelling.equals("octet") ? "uint8_t" : type.c;
            case SHORT, INT, LONG -> spelling.startsWith("unsigned ") ? "u" + type.c : type.c;
            default -> type.c;
        };
    }

    private static String parameterType(Callback cb, Param param, Recipe.CallbackType declared) {
        String type = cppType(param.type(), param.reference(), declared.name());
        if (!cb.virtual()) return type;
        if (declared.name().equals("DOMString")) type = "char*";
        else if (param.type().usesBytes()) {
            type += switch (declared.passing()) {
                case "Ref" -> "&";
                case "Value" -> "";
                default -> "*";
            };
        }
        return declared.constant() ? "const " + type : type;
    }

    static String nativeFrame(Callback callback) {
        var code = new StringBuilder("#include <stdexcept>\nnamespace {\n");
        var overrides = new StringBuilder();
        for (int i = 0; i < callback.methods().size(); i++) {
            appendMethod(code, overrides, callback, callback.methods().get(i), i);
        }
        if (callback.virtual()) {
            code.append("""
                    struct %1$s final : public %2$s {
                        std::function<int32_t(int32_t)> dispatch;
                        explicit %1$s(uint64_t handle) : dispatch(jp_listener(handle)) {}
                        static %2$s* bind(uint64_t handle) {
                            if (!handle) return nullptr;
                            auto object = std::make_shared<%1$s>(handle);
                            jp_get(handle)->implementation = object;
                            return object.get();
                        }
                    %3$s};
                    """.formatted(callback.frame(), callback.base(), overrides));
        }
        return code.append("}\n").toString();
    }

    private static void appendMethod(StringBuilder code, StringBuilder overrides, Callback callback,
                                     CallbackMethod method, int id) {
        String name = callback.frame(method);
        var fields = new StringBuilder();
        var accessors = new StringBuilder();
        var params = new ArrayList<String>();
        var args = new ArrayList<String>();
        var types = new ArrayList<String>();
        for (int i = 0; i < method.parameters().size(); i++) {
            Param param = method.parameters().get(i);
            String type = parameterType(callback, param, method.idlParameters().get(i));
            String field = "v" + i;
            types.add(type);
            params.add(type + " " + field);
            args.add(field);
            fields.append("    ").append(type).append(" ").append(field).append(";\n");
            String address = param.type() == NativeType.REFERENCE && param.reference().passing() != null ? "&" : "";
            if (param.type().usesBytes() && type.endsWith("*") && !type.endsWith("char*")) address = "*";
            accessors.append("    static auto arg").append(i).append("() { return ")
                    .append(address).append("current().").append(field).append("; }\n");
        }
        String result = cppType(method.result(), method.resultRef(), method.idlResult());
        boolean returns = method.result() != NativeType.VOID;
        if (returns) {
            fields.append("    ").append(result).append(" result{};\n");
            accessors.append("    static void setResult(").append(result).append(" value) { current().result = value; }\n");
        }
        String parameters = String.join(", ", params);
        String arguments = String.join(", ", args);
        String call = "dispatch" + (args.isEmpty() ? "" : ", " + arguments);
        code.append("""
                struct %1$s {
                %2$s    static thread_local %1$s* active;
                    static %1$s& current() {
                        if (!active) throw std::logic_error("Callback frame is outside its invocation");
                        return *active;
                    }
                %3$s    static %4$s invoke(const std::function<int32_t(int32_t)>& dispatch%5$s) {
                        %1$s frame{%6$s};
                        auto previous = active;
                        active = &frame;
                        struct Restore { %1$s* previous; ~Restore() { active = previous; } } restore{previous};
                        if (dispatch(%7$d) != 0) throw std::runtime_error("Java callback failed");
                        %8$s
                    }
                """.formatted(name, fields, accessors, result, params.isEmpty() ? "" : ", " + parameters,
                        arguments, id, returns ? "return frame.result;" : ""));
        if (callback.virtual()) {
            overrides.append("    ").append(result).append(" ").append(method.name()).append("(").append(parameters)
                    .append(method.constant() ? ") const" : ")").append(" override { return ").append(name)
                    .append("::invoke(").append(call).append("); }\n");
        } else {
            String signature = result + "(" + String.join(", ", types) + ")";
            code.append("""
                        static std::function<%s> bind(uint64_t handle) {
                            if (!handle) return {};
                            return [dispatch = jp_listener(handle)](%s) { return invoke(%s); };
                        }
                    """.formatted(signature, parameters, call));
        }
        code.append("};\nthread_local ").append(name).append("* ").append(name).append("::active = nullptr;\n");
    }

    static void writeJava(Recipe r, Callback cb, Path directory, boolean platform) throws IOException {
        var declaration = new StringBuilder(packageLine(r)).append("public interface ").append(cb.name()).append(" {\n");
        for (var method : cb.methods()) {
            declaration.append("    ").append(method.javaResult()).append(" ").append(r.callbackMethodName(method)).append("(")
                    .append(params(method.parameters())).append(");\n");
        }
        write(javaFile(directory, r, cb.name()), declaration.append("}\n").toString());
        if (!platform) return;
        String frame = cb.frame();
        String access = r.splitPackages() ? "public " : "";
        var source = new StringBuilder(JavaApiSource.apiPackage(r, true)).append(access).append("final class ").append(frame).append(" implements IntListener {\n")
                .append("    private final ").append(cb.name()).append(" callback;\n\n")
                .append("    ").append(access).append(frame).append("(").append(cb.name()).append(" callback) { this.callback = callback; }\n\n");
        var dispatch = new StringBuilder("    @Override\n    public void accept(int signal) {\n        switch (signal) {\n");
        for (int i = 0; i < cb.methods().size(); ++i) {
            var method = cb.methods().get(i);
            String prefix = "m" + i + "_";
            appendAccessors(source, r, cb.frame(method), prefix, method);
            dispatch.append("            case ").append(i).append(": ").append(prefix).append("call(); return;\n");
        }
        dispatch.append("            default: throw new com.github.xpenatan.jparser.api.JParserException(\"Unknown callback method\");\n        }\n    }\n");
        write(javaFile(directory, r, frame), source.append(dispatch).append("}\n").toString());
    }

    private static void appendAccessors(StringBuilder source, Recipe r, String frame, String prefix, CallbackMethod method) {
        var arguments = new ArrayList<String>();
        var declarations = new StringBuilder();
        var cleanup = new StringBuilder();
        for (var op : r.forOwner(frame)) {
            boolean reference = op.result() == NativeType.REFERENCE;
            String body = reference
                    ? "long handle = " + r.bindingClass() + "." + op.hook() + "();\nreturn handle == 0 ? null : new " + op.javaResult() + "(handle, false);\n"
                    : ByteTransfers.publicBody(r, op, frame);
            if (method.result() == NativeType.REFERENCE && op.name().equals("setResult")) {
                body = "if (value == null || !value.native_hasOwnership()) throw new com.github.xpenatan.jparser.api.JParserException(\"Callback must provide an independently owned object\");\n" + body;
            }
            source.append("    private ").append(op.javaResult()).append(" ").append(prefix).append(op.name()).append("(")
                    .append(params(op.parameters())).append(") {\n")
                    .append(indent(body, 8)).append("    }\n\n");
            if (reference) {
                String local = op.name();
                declarations.append(op.javaResult()).append(" ").append(local).append(" = null;\n");
                arguments.add(local + " = " + prefix + local + "()");
                cleanup.append("    com.github.xpenatan.jparser.api.NativeObject.native_endCallback(").append(local).append(");\n");
            } else if (op.parameters().isEmpty()) arguments.add(prefix + op.name() + "()");
        }
        String call = "callback." + r.callbackMethodName(method) + "(" + String.join(", ", arguments) + ")";
        String invocation = (method.result() == NativeType.VOID ? call : prefix + "setResult(" + call + ")") + ";\n";
        if (!cleanup.isEmpty()) invocation = declarations + "try {\n" + indent(invocation, 4) + "} finally {\n" + cleanup + "}\n";
        source.append("    private void ").append(prefix).append("call() {\n").append(indent(invocation, 8)).append("    }\n\n");
    }

    private CallbackFrames() {}
}
