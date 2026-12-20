package com.github.xpenatan.jparser.generator;

import com.github.xpenatan.jparser.model.*;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

final class HelperSource {
    static String cpp(Recipe r) {
        var code = new StringBuilder("""
                #pragma once
                #include <cstdint>
                #include <vector>
                #include <string>
                #include <stdexcept>
                """);
        code.append("namespace jp_").append(r.library()).append("_helpers {\n");
        for (String name : r.settings().helpers()) {
            NativeHelper h = NativeHelper.parse(name);
            String type = h.type() == NativeType.STRING ? "std::string" : h.type().c;
            if (h.array()) {
                code.append("""
                        struct %1$s {
                            std::vector<%2$s> values;
                            explicit %1$s(int32_t length) { resize(length); }
                            void resize(int32_t length) {
                                if (length < 0) throw std::out_of_range("negative length");
                                values.resize(length);
                            }
                            int32_t size() const { return static_cast<int32_t>(values.size()); }
                            %2$s get(int32_t index) const { return values.at(index); }
                            void set(int32_t index, %2$s value) { values.at(index) = value; }
                        };
                        """.formatted(name, type));
            } else {
                String params = IntStream.range(0, h.width()).mapToObj(i -> type + " " + h.component(i)).collect(Collectors.joining(", "));
                String values = IntStream.range(0, h.width()).mapToObj(h::component).collect(Collectors.joining(", "));
                code.append("struct " + name + " {\n    " + type + " storage[" + h.width() + "];\n")
                        .append("    explicit " + name + "(" + params + ") : storage{" + values + "} {}\n")
                        .append("    void set(" + params + ") { *this = " + name + "(" + values + "); }\n");
                for (int i=0; i<h.width(); i++)
                    code.append("    " + type + " " + h.component(i) + "() const { return storage[" + i + "]; }\n");
                code.append("};\n");
            }
        }
        return code.append("}\n").toString();
    }

    static void constructor(StringBuilder source, Recipe recipe, String owner, boolean platform) {
        var helper = NativeHelper.parse(owner);
        var create = recipe.forOwner(owner).stream().filter(o -> o.kind()==Recipe.Kind.CREATE).findFirst().orElseThrow();
        String params = Sources.params(create.parameters());
        source.append("    public " + owner + "(" + params + ") {\n");
        if (platform) {
            source.append("        this(allocate(" + Sources.args(create.parameters()) + "), null);\n    }\n")
                  .append("    private static long allocate(" + params + ") {\n")
                  .append(Sources.indent(ByteTransfers.publicBody(recipe, create, owner, false), 8));
        } else source.append(Sources.indent(JavaApiSource.STUB, 8));
        source.append("    }\n");
        if (helper.array()) {
            source.append("""
                        private static void checkRange(int start, int count, int length) {
                            if (start < 0 || count < 0 || start > length - count)
                                throw new IndexOutOfBoundsException("Native array copy");
                        }
                        public void copyFrom(%1$s[] source, int from, int to, int count) {
                            checkRange(from, count, source.length);
                            checkRange(to, count, size());
                            for (int i = 0; i < count; i++) set(to + i, source[from + i]);
                        }
                        public void copyTo(%1$s[] destination, int from, int to, int count) {
                            checkRange(from, count, size());
                            checkRange(to, count, destination.length);
                            for (int i = 0; i < count; i++) destination[to + i] = get(from + i);
                        }
                    """.formatted(helper.type().java));
        }
    }
    private HelperSource() {}
}
