package com.github.xpenatan.jparser.model;

import com.github.xpenatan.jparser.idl.model.IdlFile;
import com.github.xpenatan.jparser.model.Recipe.*;
import java.util.*;
import java.util.regex.Pattern;
import static com.github.xpenatan.jparser.model.NativeType.*;

/** Explicit buffer semantics on an otherwise ordinary Emscripten pointer declaration. */
public record BufferBinding(String pointer, String length, String count, String element, boolean write) {
    private static final Pattern MARKER = Pattern.compile("//\\s*\\[(-(?:BUFFER=|INVALIDATE_BUFFERS)[^]]*)]");
    public boolean producer() { return count != null; }

    public static BufferBinding of(Operation op) {
        Block block = op.block("JPARSER", "BUFFER");
        return block == null ? null : parse(op, block.body());
    }

    private static BufferBinding parse(Operation op, String body) {
        var fields = new HashMap<String,String>();
        for (String token : body.split(",")) {
            String[] pair = token.trim().split("=", 2);
            if (pair.length != 2 || fields.put(pair[0], pair[1]) != null) throw invalid(op);
        }
        String ptr = fields.remove("-BUFFER");
        String count = fields.remove("-COUNT");
        String element = fields.remove("-ELEMENT");
        String length = fields.remove("-LENGTH");
        String access = fields.remove("-ACCESS");
        if (!fields.isEmpty() || ptr == null || op.status() || !op.exposed()) throw invalid(op);
        if (count != null) {
            if (length != null || element == null || access != null || op.kind() != Kind.INSTANCE
                    || op.result() != POINTER || !op.parameters().isEmpty()
                    || !count.matches("[a-zA-Z_]\\w*") || !element.matches("[a-zA-Z_]\\w*(::[a-zA-Z_]\\w*)*")
                    || op.member() != null && op.member().kind() != MemberKind.READ_FIELD
                       && op.member().kind() != MemberKind.METHOD) throw invalid(op);
            access = ptr;
        } else if (element != null || length == null || op.kind() != Kind.STATIC && op.kind() != Kind.INSTANCE
                || op.parameters().stream().noneMatch(p -> p.type() == POINTER && p.name().equals(ptr))
                || op.parameters().stream().noneMatch(p -> (p.type() == INT || p.type() == LONG) && p.name().equals(length))) {
            throw invalid(op);
        }
        if (!"read".equals(access) && !"write".equals(access)) throw invalid(op);
        return new BufferBinding(ptr, length, count, element, "write".equals(access));
    }

    private static IllegalArgumentException invalid(Operation op) {
        return new IllegalArgumentException(op.source() + ":" + op.line() + ": invalid native buffer declaration for " + op.key());
    }

    static List<Operation> annotate(IdlFile file, List<Operation> operations) {
        if (file == null || !file.text().contains("BUFFER")) return operations;
        var lines = file.text().lines().toList();
        var result = new ArrayList<Operation>();
        var markers = new HashMap<Integer,String>();
        for (int i = 0; i < lines.size(); i++) {
            var match = MARKER.matcher(lines.get(i));
            if (match.find()) markers.put(i + 1, match.group(1));
            else if (lines.get(i).matches(".*//\\s*\\[-(?:BUFFER|INVALIDATE_BUFFERS).*"))
                throw new IllegalArgumentException(file.source() + ":" + (i + 1) + ": malformed buffer directive");
        }
        var producers = new HashSet<String>();
        var used = new HashSet<Integer>();
        for (var op : operations) {
            String marker = markers.get(op.line());
            if (marker == null || !file.source().equals(op.source()) || op.kind() == Kind.DESTROY) {
                result.add(op);
                continue;
            }
            used.add(op.line());
            boolean invalidate = marker.equals("-INVALIDATE_BUFFERS");
            if (invalidate) {
                if (op.kind() != Kind.INSTANCE) throw invalid(op);
            } else {
                var binding = parse(op, marker);
                if (binding.producer()) producers.add(op.owner());
            }
            var blocks = new ArrayList<>(op.blocks());
            blocks.add(new Block("JPARSER", invalidate ? "INVALIDATE_BUFFERS" : "BUFFER", marker, op.source(), op.line()));
            result.add(new Operation(op.owner(), op.name(), op.nativeName(), op.kind(), op.result(), op.parameters(),
                    op.symbol(), op.status(), op.source(), op.line(), List.copyOf(blocks), op.external(), op.exposed(),
                    op.reference(), op.hookSuffix(), op.member(), op.bindingName()));
        }
        for (var op : result) {
            var view = of(op);
            if (op.block("JPARSER", "INVALIDATE_BUFFERS") != null && !producers.contains(op.owner())) throw invalid(op);
            if (view != null && view.producer() && result.stream().anyMatch(other -> other.owner().equals(op.owner())
                    && other.name().equals(op.name() + "Buffer") && other.parameters().isEmpty())) throw invalid(op);
            if (view != null && view.producer() && result.stream().noneMatch(other -> other.owner().equals(op.owner())
                    && other.kind() == Kind.INSTANCE && other.name().equals(view.count())
                    && other.parameters().isEmpty() && (other.result() == INT || other.result() == LONG))) throw invalid(op);
        }
        if (!used.containsAll(markers.keySet())) throw new IllegalArgumentException(file.source() + ": unmatched buffer directive");
        return List.copyOf(result);
    }
}
