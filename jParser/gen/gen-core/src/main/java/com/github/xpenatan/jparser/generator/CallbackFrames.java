package com.github.xpenatan.jparser.generator;

import com.github.xpenatan.jparser.model.NativeType;
import com.github.xpenatan.jparser.model.Recipe;
import com.github.xpenatan.jparser.model.Recipe.Callback;
import com.github.xpenatan.jparser.model.Recipe.Param;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;

import static com.github.xpenatan.jparser.generator.Sources.*;

/** A typed native callback borrows its stack frame for the duration of the Java upcall. */
final class CallbackFrames {
    private static String cppType(NativeType type, Recipe.Ref ref) {
        if (ref != null && ref.isArray()) return "std::vector<" + ref.cppType() + ">";
        if (ref != null && ref.isEnum()) return ref.cppType();
        return switch (type) {
            case STRING -> "std::string";
            case BUFFER -> "std::vector<uint8_t>";
            case POINTER -> "void*";
            case REFERENCE -> ref.cppType() + (ref.byValue() ? "" : ref.byReference() ? "&" : "*");
            case BOOL -> "bool";
            default -> type.c;
        };
    }

    static String nativeFrame(Callback callback) {
        String name = callback.frame();
        var fields = new StringBuilder();
        var accessors = new StringBuilder();
        var params = new ArrayList<String>();
        var args = new ArrayList<String>();
        var types = new ArrayList<String>();
        for (int i = 0; i < callback.parameters().size(); i++) {
            Param param = callback.parameters().get(i);
            String type = cppType(param.type(), param.reference());
            String field = "v" + i;
            types.add(type);
            params.add(type + " " + field);
            args.add(field);
            fields.append("    ").append(type).append(" ").append(field).append(";\n");
            boolean objectAddress = param.type() == NativeType.REFERENCE && param.reference().passing() != null;
            accessors.append("    static ").append(objectAddress ? param.reference().cppType() + "*" : type).append(" arg").append(i)
                    .append(objectAddress ? "() { return &current()." : "() { return current().").append(field).append("; }\n");
        }
        String result = cppType(callback.result(), callback.resultRef());
        boolean returns = callback.result() != NativeType.VOID;
        if (returns) {
            fields.append("    ").append(result).append(" result{};\n");
            accessors.append("    static void setResult(").append(result).append(" value) { current().result = value; }\n");
        }
        String signature = result + "(" + String.join(", ", types) + ")";
        return """
                #include <stdexcept>
                namespace {
                struct %1$s {
                %2$s    static thread_local %1$s* active;
                    static %1$s& current() {
                        if (!active) throw std::logic_error("Callback frame is outside its invocation");
                        return *active;
                    }
                %3$s    static std::function<%4$s> bind(uint64_t handle) {
                        if (!handle) return {};
                        return [dispatch = jp_listener(handle)](%5$s) -> %6$s {
                            %1$s frame{%7$s};
                            auto previous = active;
                            active = &frame;
                            struct Restore { %1$s* previous; ~Restore() { active = previous; } } restore{previous};
                            if (dispatch(0) != 0) throw std::runtime_error("Java callback failed");
                            %8$s
                        };
                    }
                };
                thread_local %1$s* %1$s::active = nullptr;
                }
                """.formatted(name, fields, accessors, signature, String.join(", ", params), result,
                        String.join(", ", args), returns ? "return frame.result;" : "");
    }

    static void writeJava(Recipe r, Callback cb, Path directory, boolean platform) throws IOException {
        String declaration = "public interface " + cb.name() + " {\n    " + cb.javaResult()
                + " invoke(" + params(cb.parameters()) + ");\n}\n";
        write(javaFile(directory, r, cb.name()), packageLine(r) + declaration);
        if (!platform) return;
        String frame = cb.frame();
        var source = new StringBuilder(JavaApiSource.apiPackage(r, true)).append("final class ").append(frame).append(" implements IntListener {\n")
                .append("    private final ").append(cb.name()).append(" callback;\n\n")
                .append("    ").append(frame).append("(").append(cb.name()).append(" callback) { this.callback = callback; }\n\n");
        boolean borrowed = cb.parameters().stream().anyMatch(p -> p.type() == NativeType.REFERENCE);
        if (borrowed) source.append("    private static final class Scope implements ").append(r.lifetimeName()).append(" {\n        boolean alive = true;\n        public boolean jParserAlive() { return alive; }\n    }\n\n");
        var arguments = new ArrayList<String>();
        for (var op : r.forOwner(frame)) {
            boolean reference = op.result() == NativeType.REFERENCE;
            String body = reference
                    ? "long handle = "+r.bindingClass()+"." + op.hook() + "();\nreturn handle == 0 ? null : new " + op.javaResult() + "(handle, scope);\n"
                    : ByteTransfers.publicBody(r, op, frame);
            source.append("    private ").append(op.javaResult()).append(" ").append(op.name()).append("(")
                    .append(reference ? "Scope scope" : params(op.parameters())).append(") {\n")
                    .append(indent(body, 8)).append("    }\n\n");
            if (op.parameters().isEmpty()) arguments.add(op.name() + (reference ? "(scope)" : "()"));
        }
        String call = "callback.invoke(" + String.join(", ", arguments) + ")";
        String invocation = (cb.result() == NativeType.VOID ? call : "setResult(" + call + ")") + ";\n";
        if (borrowed) invocation = "Scope scope = new Scope();\ntry {\n" + indent(invocation, 4) + "} finally {\n    scope.alive = false;\n}\n";
        source.append("    @Override\n    public void accept(int signal) {\n").append(indent(invocation, 8)).append("    }\n}\n");
        write(javaFile(directory, r, frame), source.toString());
    }

    private CallbackFrames() {}
}
