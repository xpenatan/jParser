package com.github.xpenatan.jparser.generator;

import com.github.xpenatan.jparser.model.Recipe;
import java.io.IOException;
import java.nio.file.Path;
import static com.github.xpenatan.jparser.generator.Sources.*;

final class EnumBindings {
    static void writeJava(Recipe recipe, Recipe.Ref type, Path directory, boolean platform) throws IOException {
        String name = type.cppType();
        String pkg = type.javaType().substring(0, type.javaType().lastIndexOf('.'));
        var file = directory.resolve(type.javaType().replace('.', '/') + ".java");
        var source = new StringBuilder("package " + pkg + ";\n\n")
                .append("import com.github.xpenatan.jparser.api.NativeEnum;\n");
        if (platform) source.append("import ").append(recipe.bindingType()).append(";\n");
        source.append("\npublic enum ").append(name).append(" implements NativeEnum<").append(name).append("> {\n")
                .append("""
                    /**
                     * Shared temporary value for combinations and unknown native values.
                     * Use immediately. Do not store it. This value is not thread-safe.
                     */
                """).append("    CUSTOM");
        if (!platform) {
            String stub = JavaApiSource.STUB.strip();
            source.append(",\n    ").append(String.join(",\n    ", type.enumNames()))
                    .append(";\n\n    public int getValue() { ").append(stub).append(" }\n\n")
                    .append("    public ").append(name).append(" getCustom() { return CUSTOM; }\n\n")
                    .append("    public ").append(name).append(" setValue(int value) { ").append(stub).append(" }\n\n")
                    .append("    public static ").append(name).append(" fromValue(int value) { ").append(stub).append(" }\n}\n");
            write(file, source.toString());
            return;
        }

        var getters = recipe.forOwner(name);
        if (getters.size() != type.enumValues().size()) {
            throw new IllegalArgumentException("Regenerate the binding recipe for native enum " + name);
        }
        source.append("(0),\n");
        for (int i = 0; i < getters.size(); i++) {
            String getter = i == 0 ? "firstValue" : recipe.bindingClass() + "." + getters.get(i).hook();
            source.append("    ").append(type.enumNames().get(i)).append("(").append(getter).append("())")
                    .append(i + 1 == getters.size() ? ";\n" : ",\n");
        }
        source.append("""

                    private static int firstValue() {
                        %1$s.ensureReady();
                        return %1$s.%2$s();
                    }

                    private static int customValue;
                    private final int value;

                    %3$s(int value) {
                        this.value = value;
                    }

                    public int getValue() {
                        return this == CUSTOM ? customValue : value;
                    }

                    public %3$s getCustom() {
                        return CUSTOM;
                    }

                    public %3$s setValue(int value) {
                        if (this != CUSTOM) throw new com.github.xpenatan.jparser.api.JParserException("Only CUSTOM can be changed");
                        customValue = value;
                        return this;
                    }

                    private static final java.util.Map<Integer, %3$s> BY_VALUE = new java.util.HashMap<>();

                    static {
                        for (var item : values()) {
                            if (item != CUSTOM) BY_VALUE.putIfAbsent(item.value, item);
                        }
                    }

                    public static %3$s fromValue(int value) {
                        var item = BY_VALUE.get(value);
                        return item != null ? item : CUSTOM.setValue(value);
                    }
                }
                """.formatted(recipe.bindingClass(), getters.get(0).hook(), name));
        write(file, source.toString());
    }

    private EnumBindings() {}
}
