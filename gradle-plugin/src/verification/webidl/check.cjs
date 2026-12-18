const assert = require("node:assert/strict");
const createModule = require(process.argv[2]);

async function check() {
    const module = await createModule();
    const method = new module.MethodTest(4);
    try {
        const description = method.describe("\u03b2", 3);
        assert.equal(method.describe("", 0), "4");
        assert.equal(method.describe("A\u0000B", 3), "A7");
        assert.equal(description, "\u03b27");
    } finally {
        module.destroy(method);
    }
    const prefix = new module.NativeText();
    const text = new module.NativeText();
    try {
        prefix.append(91);
        for (const byte of Buffer.from("A\u0000β", "utf8")) text.append(byte);
        const surrounded = module.Transfers.prototype.surround(prefix, text);
        const bytes = Array.from({length: surrounded.size()}, (_, i) => surrounded.at(i));
        assert.deepEqual(bytes, [...Buffer.from("[A\u0000β[", "utf8")]);
    } finally {
        module.destroy(text);
        module.destroy(prefix);
    }
    const item = new module.SampleValue(35);
    const items = new module.NativeObjects_SampleValue();
    try {
        items.append(item);
        assert.equal(module.SampleValues.prototype.sumObjects(items), 42);
    } finally {
        module.destroy(items);
        module.destroy(item);
    }
    const callbacks = new module.CallbackTest();
    const listener = new module.ArrayCallbackImpl();
    const result = new module.NativeInts();
    try {
        listener.invoke = address => {
            const input = module.wrapPointer(address, module.NativeInts);
            assert.equal(input.size(), 2);
            assert.equal(input.at(0), -17);
            assert.equal(input.at(1), 12345);
            result.append(input.at(1) + input.at(0));
            result.append(input.at(0));
            return module.getPointer(result);
        };
        callbacks.setArrayCallback(listener);
        const received = callbacks.callArray();
        assert.equal(received.size(), 2);
        assert.equal(received.at(0), 12328);
        assert.equal(received.at(1), -17);

        for (const [mode, nativeValue] of [[module.Disabled, -9], [module.Reading, 27], [module.Writing, 94]]) {
            assert.equal(mode, nativeValue);
            assert.equal(module.EnumTest.prototype.nativeValue(mode), nativeValue);
            assert.equal(module.EnumTest.prototype.modeForValue(nativeValue), mode);
        }
        const modes = new module.ModeCallbackImpl();
        try {
            modes.invoke = mode => {
                assert.equal(mode, module.Reading);
                return module.Writing;
            };
            callbacks.setModeCallback(modes);
            assert.equal(callbacks.callMode(module.Reading), module.Writing);
        } finally {
            callbacks.setModeCallback(0);
            module.destroy(modes);
        }

        const wide = new module.WideCallbackImpl();
        const wideResult = new module.NativeWide(0xf1234567, 0x89abcde8);
        try {
            wide.invoke = (signed, bits) => {
                assert.equal(signed, -7n);
                assert.equal(BigInt.asUintN(64, bits), 0xf123456789abcdefn);
                return module.getPointer(wideResult);
            };
            callbacks.setWideCallback(wide);
            assert.equal(BigInt.asUintN(64, callbacks.callWide()), 0xf123456789abcde8n);
        } finally {
            callbacks.setWideCallback(0);
            module.destroy(wide);
            module.destroy(wideResult);
        }

        console.log("Emscripten WebIDL Binder transfer, callback and enum checks passed");
    } finally {
        callbacks.setArrayCallback(0);
        module.destroy(callbacks);
        module.destroy(listener);
        module.destroy(result);
    }
}

check().catch(error => { console.error(error); process.exitCode = 1; });
