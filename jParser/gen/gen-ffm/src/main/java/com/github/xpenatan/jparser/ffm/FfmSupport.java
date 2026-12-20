package com.github.xpenatan.jparser.ffm;

import com.github.xpenatan.jparser.model.Recipe;
import java.io.IOException;
import java.nio.file.Path;
import static com.github.xpenatan.jparser.generator.Sources.*;

final class FfmSupport {
    static void generate(Recipe r, Path dir) throws IOException {
        if (r.settings().downcallHelper()) write(javaFile(dir,r,"FFMDowncallHelper"), packageLine(r) + """
                import java.lang.foreign.*;
                import java.lang.invoke.MethodHandle;

                public final class FFMDowncallHelper {
                    private FFMDowncallHelper() {}
                    public static MethodHandle downcallDefault(String name, FunctionDescriptor signature) {
                        return bind(name, signature);
                    }
                    /** Only for extremely short calls which never upcall or block. */
                    public static MethodHandle downcallCritical(String name, FunctionDescriptor signature) {
                        return bind(name, signature, Linker.Option.critical(false));
                    }
                    private static MethodHandle bind(String name, FunctionDescriptor signature, Linker.Option... options) {
                        @TYPE.ensureReady();
                        var address = SymbolLookup.loaderLookup().find(name).orElseThrow(() -> new UnsatisfiedLinkError(name));
                        return Linker.nativeLinker().downcallHandle(address, signature, options);
                    }
                }
                """.replace("@TYPE", r.bindingType()));
        if (r.settings().nativeUtils()) write(javaFile(dir,r,"NativeUtils"), packageLine(r) + """
                import java.lang.foreign.MemorySegment;
                import java.nio.ByteBuffer;

                public final class NativeUtils {
                    private NativeUtils() {}
                    /** Base of this direct view. Keep the buffer alive until after the last native access. */
                    public static long address(ByteBuffer view) {
                        if (!view.isDirect()) throw new com.github.xpenatan.jparser.api.JParserException("Expected a direct buffer");
                        return MemorySegment.ofBuffer(view.duplicate().clear()).address();
                    }
                    public static void copyToByteBuffer(MemorySegment source, ByteBuffer destination, long offset, int count) {
                        MemorySegment.copy(source, offset, MemorySegment.ofBuffer(destination), 0, count);
                    }
                    public static void copyFromByteBuffer(ByteBuffer source, MemorySegment destination, long offset, int count) {
                        MemorySegment.copy(MemorySegment.ofBuffer(source), 0, destination, offset, count);
                    }
                }
                """);
    }

    private FfmSupport() {}
}
