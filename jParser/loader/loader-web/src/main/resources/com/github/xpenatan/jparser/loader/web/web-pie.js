// Appended to the existing Emscripten factory. The Wasm GC game owns memory.
// A JavaScript launcher has no linear memory, so it gets a private native heap.
(function(factory, url) {
    function layout(module) {
        const sections = WebAssembly.Module.customSections(module, "dylink.0");
        if (sections.length !== 1) throw new Error("Expected a single dylink.0 section");
        const data = new Uint8Array(sections[0]);
        let offset = 0;
        function field() {
            let value = 0;
            for (let shift = 0; shift <= 28 && offset < data.length; shift += 7) {
                const byte = data[offset++];
                value += (byte & 127) * 2 ** shift;
                if (!(byte & 128) && value <= 0xffffffff) return value;
            }
            throw new Error("Invalid dylink.0 integer");
        }
        while (offset < data.length) {
            const kind = field(), count = field(), end = offset + count;
            if (end > data.length) throw new Error("Truncated dylink.0");
            if (kind === 1) {
                const size = field(), align = field(), slots = field(), tableAlign = field();
                if (offset !== end || !size || align > 30 || tableAlign > 30) break;
                return {size, alignment: 2 ** align, slots, tableBase: 2 ** tableAlign};
            }
            offset = end;
        }
        throw new Error("Invalid dylink.0 memory info");
    }

    factory.jpStart = async function(tea, module) {
        if (!module) {
            const response = await fetch(url);
            if (!response.ok) throw new Error("Cannot load " + url + " (" + response.status + ")");
            module = await WebAssembly.compile(await response.arrayBuffer());
        }
        const requirements = layout(module);
        const memory = tea ? tea.memory : new WebAssembly.Memory({initial: 256, maximum: 32768});
        let cursor = 1024;
        let native;
        let buffer = memory.buffer;
        function refresh() {
            if (buffer !== memory.buffer) {
                buffer = memory.buffer;
                if (native) native.jp_refresh_heap();
            }
        }
        function reserve(size, alignment) {
            const count = size + alignment - 1;
            if (!(size > 0) || count > 0x7fffffff) throw new Error("Invalid native allocation");
            const start = tea ? tea.reserve(count) : cursor;
            const end = start + count;
            if (!tea) {
                cursor = end;
                const extra = end - memory.buffer.byteLength;
                if (extra > 0) memory.grow(Math.ceil(extra / 65536));
            }
            refresh();
            if (start <= 0 || end > buffer.byteLength) throw new Error("Native allocation outside linear memory");
            return Math.ceil(start / alignment) * alignment;
        }

        const base = reserve(requirements.size, requirements.alignment);
        const stackSize = Math.ceil(@JP_STACK_SIZE@ / 16) * 16;
        const low = reserve(stackSize, 16);
        const high = low + stackSize;
        const table = new WebAssembly.Table({element: "anyfunc", initial: requirements.tableBase + requirements.slots});
        const stack = new WebAssembly.Global({value: "i32", mutable: true}, high);
        // The initial break is a symbol for libc. All real emmalloc regions are
        // obtained via the wrapped sbrk, including allocations from constructors.
        const bounds = {__stack_low: low, __stack_high: high, __heap_base: high};
        const symbol = value => new WebAssembly.Global({value: "i32"}, value);
        return factory({
            wasmMemory: memory,
            jpRefresh: refresh,
            jpAllocateRegion: size => reserve(size, 16),
            instantiateWasm(imports, receive) {
                imports.env = Object.assign({}, imports.env, {memory, __memory_base: base,
                    __table_base: requirements.tableBase, __indirect_function_table: table, __stack_pointer: stack});
                const exports = {memory, __indirect_function_table: table, __stack_pointer: stack};
                for (const [key, value] of Object.entries(bounds)) {
                    imports["GOT.mem"][key].value = value;
                    exports[key] = symbol(value);
                }
                native = new WebAssembly.Instance(module, imports).exports;
                // PIE exports data offsets. Emscripten's main-module glue expects
                // absolute addresses in the GOT before constructors are invoked.
                for (const [key, value] of Object.entries(native)) {
                    exports[key] = value instanceof WebAssembly.Global ? symbol(value.value + base) : value;
                }
                exports.__wasm_call_ctors = () => {
                    native.__wasm_apply_data_relocs?.();
                    native.__wasm_call_ctors();
                };
                receive({exports}, module);
                return exports;
            }
        });
    };
})(jp_@JP_NAME@, new URL("@JP_NAME@.wasm", document.currentScript.src));
