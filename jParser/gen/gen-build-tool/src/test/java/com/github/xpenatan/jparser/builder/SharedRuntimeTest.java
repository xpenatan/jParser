package com.github.xpenatan.jparser.builder;

import com.github.xpenatan.jparser.api.NativeBuffer;
import com.github.xpenatan.jparser.api.NativeMemory;
import com.github.xpenatan.jparser.builder.tool.LibraryBackend;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class SharedRuntimeTest {
    @TempDir Path root;

    // A view needs no native allocation. Simulate independent heaps with equal numeric addresses.
    private static final class Memory extends NativeMemory {
        final int id;
        final NativeBuffer.Scope scope = new NativeBuffer.Scope(() -> true);
        Memory(int id) { this.id = id; }
        protected int domain() { return id; }
        protected long access(int op, long address, long value) {
            throw new AssertionError("Unexpected allocation or transfer");
        }
        NativeBuffer range(long size) { return view(scope, 100, size, true); }
    }

    @Test void zeroCopySlicesPinTheProducerAndCheckTheActualMemory() {
        var producer = new Memory(1);
        var peer = new Memory(1);
        var foreign = new Memory(2);
        var data = producer.range(32);
        var slice = data.slice(3, 20).slice(5, 4);
        assertEquals(0, data.slice(32, 0).byteSize());
        assertThrows(IndexOutOfBoundsException.class, () -> data.slice(1, Long.MAX_VALUE));
        assertThrows(IndexOutOfBoundsException.class, () -> data.slice(-1, 1));
        assertThrows(IndexOutOfBoundsException.class, () -> data.slice(0, -1));
        assertThrows(IllegalArgumentException.class, () -> slice.asReadOnly().slice(0, 1).borrow(peer, true));
        assertThrows(IllegalArgumentException.class, () -> slice.borrow(foreign, false));
        var lease = slice.borrow(peer, true);
        assertEquals(108, lease.address());
        assertEquals(4, lease.intSize());
        assertThrows(IllegalStateException.class, producer.scope::invalidate);
        lease.close();
        lease.close();
        assertThrows(IllegalStateException.class, lease::address);
        producer.scope.invalidate();
        assertThrows(IllegalStateException.class, data::byteSize);
        assertThrows(IllegalStateException.class, () -> slice.borrow(peer, true));
        try (var big = producer.range(1L << 32).borrow(peer, false)) {
            assertThrows(IllegalArgumentException.class, big::intSize);
        }
    }

    private static final String IDL = """
            interface Mesh {
                void Mesh();
                long size();
                readonly attribute any Data; //[-BUFFER=read, -COUNT=size, -ELEMENT=Vertex]
                void reset(); //[-INVALIDATE_BUFFERS]
                static void upload(any bytes, long count); //[-BUFFER=bytes, -LENGTH=count, -ACCESS=read]
                static void opaque(any user);
            };

            interface IndexedMesh {
                void IndexedMesh();
            };

            IndexedMesh implements Mesh;
            """;

    private Builder library(String text) throws Exception {
        var path = Files.createDirectories(root.resolve("src/main/cpp"));
        Files.writeString(path.resolve("mesh.idl"), text);
        return Builder.library(root.toFile(), "mesh", "demo.mesh", "Mesh.hpp")
                .facadeName("MeshApi").coreSource(root.resolve("core").toFile()).baseSource(root.resolve("base").toFile())
                .adapterSource(LibraryBackend.JNI, root.resolve("jni").toFile())
                .jni("test", j -> { j.cmake("-DBUILD_SHARED_LIBS=ON"); j.windows(); });
    }

    @Test void onlyAnnotatedPointersGainCheckedViewsAndOverloads() throws Exception {
        var sdk = library(IDL);
        var generated = sdk.generate().toPath();
        var handle = Files.readString(root.resolve("jni/demo/mesh/Mesh.java"));
        var facade = Files.readString(root.resolve("jni/demo/mesh/MeshApi.java"));
        assertTrue(handle.contains("NativeBuffer getDataBuffer()"));
        assertTrue(handle.contains("long getData()"));
        assertTrue(facade.contains("owner.jParserHandleAsMesh("));
        assertTrue(facade.contains("upload(long bytes, int count)"));
        assertTrue(facade.contains("upload(com.github.xpenatan.jparser.api.NativeBuffer bytes)"));
        assertTrue(facade.contains("upload(__lease.address(), __lease.intSize())"));
        assertTrue(facade.contains("opaque(long user)"));
        assertFalse(facade.contains("NativeBuffer user"));
        assertFalse(facade.contains("copyBytes"));
        assertTrue(Files.readString(generated.resolve("abi/src/mesh.cpp")).contains("sizeof(Vertex)"));
        assertTrue(sdk.plan().apiDependencies("x").contains("com.github.xpenatan.jParser:api-core:x"));
        for (var backend : LibraryBackend.values())
            assertTrue(sdk.plan().dependencies(backend, "x", "x", "x").api().contains("com.github.xpenatan.jParser:api-core:x"));
    }

    @Test void invalidBufferMetadataFailsDuringPlanning() throws Exception {
        for (String bad : List.of("COUNT=unknown", "ELEMENT=void*", "LENGTH=missing", "ACCESS=invalid", "BUFFER=wrong")) {
            String key = bad.substring(0, bad.indexOf('='));
            String pattern = key.equals("BUFFER") ? "BUFFER=bytes" : key + "=\\w+";
            var sdk = library(IDL.replaceAll(pattern, bad));
            assertThrows(IllegalArgumentException.class, sdk::plan, bad);
        }
    }
}
