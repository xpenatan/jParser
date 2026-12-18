package com.github.xpenatan.jparser.generator;

import com.github.xpenatan.jparser.model.Recipe;
import java.io.IOException;
import java.nio.file.Path;
import static com.github.xpenatan.jparser.generator.Sources.*;

final class EnumBindings {
    static void writeJava(Recipe recipe, Recipe.Ref type, Path directory) throws IOException {
        var names = type.enumNames() != null ? type.enumNames() : type.enumValues().stream().map(value -> value.substring(value.lastIndexOf(':') + 1)).toList();
        String name = type.cppType();
        String pkg = type.javaType().substring(0, type.javaType().lastIndexOf('.'));
        var source = new StringBuilder("package " + pkg + ";\n\n").append("public enum ").append(name).append(" {\n    ")
                .append(String.join(",\n    ", names)).append(";\n\n    public static ").append(name)
                .append(" fromWire(int value) {\n        return switch (value) {\n");
        for (int i = 0; i < names.size(); i++) source.append("            case ").append(i).append(" -> ").append(names.get(i)).append(";\n");
        source.append("            default -> throw new IllegalArgumentException(\"Invalid enum value \" + value);\n        };\n    }\n}\n");
        write(directory.resolve(type.javaType().replace('.', '/') + ".java"), source.toString());
    }

    static String nativeMapping(Recipe.Ref type) {
        String name = type.cppType();
        var source = new StringBuilder("#include <stdexcept>\nnamespace { namespace jp_enum_").append(name)
                .append(" {\n").append(name).append(" fromWire(int32_t value) {\n    switch (value) {\n");
        for (int i = 0; i < type.enumValues().size(); i++) source.append("        case ").append(i).append(": return ").append(type.enumValues().get(i)).append(";\n");
        source.append("        default: throw std::invalid_argument(\"Invalid enum ordinal\");\n    }\n}\nint32_t toWire(").append(name).append(" value) {\n");
        for (int i = 0; i < type.enumValues().size(); i++) source.append("    if (value == ").append(type.enumValues().get(i)).append(") return ").append(i).append(";\n");
        return source.append("    throw std::invalid_argument(\"Unknown native enum value\");\n}\n}}\n").toString();
    }

    private EnumBindings() {}
}
