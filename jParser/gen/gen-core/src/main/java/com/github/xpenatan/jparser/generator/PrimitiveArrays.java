package com.github.xpenatan.jparser.generator;

import com.github.xpenatan.jparser.model.NativeType;
import com.github.xpenatan.jparser.model.Recipe;
import java.io.IOException;
import java.nio.file.Path;
import static com.github.xpenatan.jparser.generator.Sources.*;

/** Primitive arrays use the existing owned byte-transfer ABI in little-endian element order. */
final class PrimitiveArrays {
    static String arraySupport() {
        return """
                #include <cstring>
                #include <type_traits>
                #include <memory>
                namespace {
                template<class T> void jp_element_bytes(void* destination, const void* source) {
                    const uint16_t marker = 1;
                    auto out = static_cast<uint8_t*>(destination);
                    auto in = static_cast<const uint8_t*>(source);
                    if (*reinterpret_cast<const uint8_t*>(&marker)) std::memcpy(out, in, sizeof(T));
                    else for (size_t i = 0; i < sizeof(T); ++i) out[i] = in[sizeof(T) - 1 - i];
                }
                // std::vector<bool> has no contiguous bool* storage.
                std::unique_ptr<bool[]> jp_read_bools(uint64_t handle) {
                    const auto& data = jp_bytes(handle);
                    auto values = std::make_unique<bool[]>(data.size());
                    for (size_t i = 0; i < data.size(); ++i) values[i] = data[i] != 0;
                    return values;
                }
                void jp_copy_bools(uint64_t handle, const std::unique_ptr<bool[]>& values) {
                    auto& data = jp_bytes(handle);
                    for (size_t i = 0; i < data.size(); ++i) data[i] = values[i] ? 1 : 0;
                }
                template<class T> std::vector<T> jp_read_array(uint64_t handle) {
                    const auto& data = jp_bytes(handle);
                    if (data.size() % sizeof(T)) throw std::invalid_argument("Invalid array byte count");
                    std::vector<T> values(data.size() / sizeof(T));
                    for (size_t i = 0; i < values.size(); ++i) {
                        if constexpr (std::is_same_v<T, bool>) {
                            static_assert(sizeof(bool) == 1);
                            values[i] = data[i] != 0;
                        } else {
                            T value;
                            jp_element_bytes<T>(&value, data.data() + i * sizeof(T));
                            values[i] = value;
                        }
                    }
                    return values;
                }
                template<class T> void jp_copy_array(uint64_t handle, const std::vector<T>& values) {
                    auto& data = jp_bytes(handle);
                    if (data.size() / sizeof(T) != values.size()) throw std::invalid_argument("Native array changed length");
                    for (size_t i = 0; i < values.size(); ++i) {
                        if constexpr (std::is_same_v<T, bool>) {
                            data[i] = values[i] ? 1 : 0;
                        } else {
                            T value = values[i];
                            jp_element_bytes<T>(data.data() + i * sizeof(T), &value);
                        }
                    }
                }
                template<class T> std::vector<T> jp_read_pointers(uint64_t handle) {
                    auto handles = jp_read_array<uint64_t>(handle);
                    std::vector<T> objects;
                    objects.reserve(handles.size());
                    for (uint64_t value : handles) objects.push_back(reinterpret_cast<T>(static_cast<uintptr_t>(value)));
                    return objects;
                }
                template<class T> uint64_t jp_pack_array(const std::vector<T>& values) {
                    if (values.size() > INT32_MAX / sizeof(T)) throw std::length_error("Array too large");
                    bytes data(values.size() * sizeof(T));
                    uint64_t handle = reinterpret_cast<uintptr_t>(&data);
                    jp_copy_array(handle, values);
                    return jp_save_bytes(data);
                }
                }
                """;
    }

    static void writeJava(Recipe recipe, Path dir) throws IOException {
        String access = recipe.splitPackages() ? "public " : "";
        var source = new StringBuilder(packageLine(recipe)).append(access).append("final class JParserArrays {\n    private JParserArrays() {}\n\n");
        var types = new java.util.LinkedHashSet<NativeType>();
        var objects = new java.util.HashSet<String>();
        for (var array : recipe.arrayTypes()) {
            if (!array.isObjectArray()) { types.add(array.element()); continue; }
            if (!objects.add(array.javaType())) continue;
            types.add(NativeType.LONG);
            String element = array.cppType().substring(0, array.cppType().length() - 1);
            String accessor = recipe.isBase(element) ? "native_getAddressAs" + element : "native_getAddressLong";
            source.append("    static byte[] encode(").append(array.javaType()).append(" values, String target) {\n")
                    .append("        long[] handles = new long[values.length];\n")
                    .append("        for (int i = 0; i < values.length; i++) handles[i] = values[i] == null ? 0L : values[i].").append(accessor).append("(target);\n")
                    .append("        return encode(handles);\n    }\n\n");
        }
        for (var type : types) {
            String name = type.java;
            int width = switch (type) { case BOOL, BYTE -> 1; case SHORT -> 2; case INT, FLOAT -> 4; case LONG, DOUBLE -> 8; default -> throw new IllegalArgumentException(name); };
            String bits = switch (type) {
                case BOOL -> "value[i] ? 1L : 0L";
                case FLOAT -> "Float.floatToRawIntBits(value[i])";
                case DOUBLE -> "Double.doubleToRawLongBits(value[i])";
                default -> "value[i]";
            };
            String cast = switch (type) { case BOOL -> "bits != 0"; case FLOAT -> "Float.intBitsToFloat((int) bits)";
                case DOUBLE -> "Double.longBitsToDouble(bits)"; default -> "(" + name + ") bits"; };
            source.append("""
                        static byte[] encode(%1$s[] value) {
                            if (value.length > Integer.MAX_VALUE / %2$d) throw new com.github.xpenatan.jparser.api.JParserException("Array too large");
                            byte[] bytes = new byte[value.length * %2$d];
                            for (int i = 0; i < value.length; i++) {
                                long bits = %3$s;
                                for (int j = 0; j < %2$d; j++) bytes[i * %2$d + j] = (byte) (bits >>> (j * 8));
                            }
                            return bytes;
                        }

                        static void copy(byte[] bytes, %1$s[] value) {
                            if (bytes.length %% %2$d != 0 || bytes.length / %2$d != value.length) throw new com.github.xpenatan.jparser.api.JParserException("Invalid array length");
                            for (int i = 0; i < value.length; i++) {
                                long bits = 0;
                                for (int j = 0; j < %2$d; j++) bits |= (bytes[i * %2$d + j] & 255L) << (j * 8);
                                value[i] = %4$s;
                            }
                        }

                        static %1$s[] decode%5$s(byte[] bytes) {
                            %1$s[] value = new %1$s[bytes.length / %2$d];
                            copy(bytes, value);
                            return value;
                        }

                    """.formatted(name, width, bits, cast, Recipe.title(name)));
        }
        String code = source.append("}\n").toString();
        if (recipe.splitPackages()) code = code.replace("    static ", "    public static ");
        write(javaFile(dir, recipe, "JParserArrays"), code);
    }

    private PrimitiveArrays() {}
}
