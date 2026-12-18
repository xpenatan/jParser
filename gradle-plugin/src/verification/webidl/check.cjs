const assert = require("node:assert/strict");
const createModule = require(process.argv[2]);

async function check() {
    const module = await createModule();
    assert.deepEqual([module.TEST_DEFAULT, module.TEST_FIRST, module.TEST_SECOND, module.e_val,
        module.testEnum, module.e_namespace_val], [1, 2, 4, 34, 35, 78]);
    const enums = new module.EnumTest(module.Disabled);
    try {
        assert.equal(enums.get_classMode(), 34);
        enums.set_globalMode(module.TEST_SECOND);
        assert.equal(enums.get_globalMode(), 4);
        assert.equal(enums.echoScoped(module.testEnum), 35);
        assert.equal(enums.echoNamespace(module.e_namespace_val), 78);
        assert.equal(enums.set_classMode, undefined);
        enums.skipMethod();
    } finally {
        module.destroy(enums);
    }
    const cases = [
        ["plus", 11, 9],
        ["minus", 7, 9],
        ["times", 18, 9],
        ["divide", 4, 9],
        ["modulo", 1, 9],
        ["assign", 2, 2],
        ["plusAssign", 11, 11],
        ["minusAssign", 7, 7],
        ["timesAssign", 18, 18],
        ["divideAssign", 4, 4],
        ["moduloAssign", 1, 1],
        ["bitAnd", 0, 9],
        ["bitOr", 11, 9],
        ["bitXor", 11, 9],
        ["leftShift", 36, 9],
        ["rightShift", 2, 9],
        ["andAssign", 0, 0],
        ["orAssign", 11, 11],
        ["xorAssign", 11, 11],
        ["leftAssign", 36, 36],
        ["rightAssign", 2, 2],
        ["equalTo", false, 9],
        ["notEqualTo", true, 9],
        ["lessThan", false, 9],
        ["greaterThan", true, 9],
        ["atMost", false, 9],
        ["atLeast", true, 9],
        ["logicalAnd", true, 9],
        ["logicalOr", true, 9],
        ["compareTo", 1, 9],
        ["at", 11, 9],
    ];
    for (const [name, expected, state] of cases) {
        const operand = new module.Operand(9);
        try {
            assert.equal(operand[name](2), expected, name);
            assert.equal(operand.read(), state, name + " receiver");
        } finally {
            module.destroy(operand);
        }
    }
    const nested = new module.NestedOperand(9);
    try {
        assert.equal(nested.scaled(), 27);
        assert.equal(nested.scaled(4), 36);
        assert.equal(nested.plus(2), 11);
        assert.equal(nested.compareTo(9), 0);
        assert.equal(nested.compareTo(10), -1);
        nested.set_slots(1, 33);
        for (const index of [-1, 2]) {
            assert.throws(() => nested.get_slots(index));
            assert.throws(() => nested.set_slots(index, 0));
        }
        assert.equal(nested.get_slots(1), 33);
    } finally {
        module.destroy(nested);
    }
    console.log("Emscripten Binder 31 operators, inherited calls and bounds checks pass");

    const helper = module.TestObjectHelper.prototype;
    const baseCount = helper.baseDestroyed(), derivedCount = helper.derivedDestroyed();
    const child = new module.TestDerived(7);
    try {
        const view = child.asBase();
        const pointer = helper.getPointer(child);
        assert.ok(child instanceof module.TestBase);
        assert.notEqual(pointer, 0);
        assert.equal(helper.getPointer(module.NULL), 0);
        assert.equal(module.getPointer(child), pointer);
        assert.equal(helper.getPointer(view), pointer);
        assert.equal(module.wrapPointer(pointer, module.TestBase), view);
        assert.equal(module.castObject(child, module.TestBase), view);
        assert.ok(module.compare(view, child));
        child.add(3);
        assert.equal(child.value(), 10);
        assert.equal(view.value(), 10);
        assert.equal(child.score(), 20);
        assert.equal(helper.readScore(view), 20);
        assert.equal(view.offset(1), 11);
        assert.equal(child.offset(1, 2), 13);
    } finally {
        module.destroy(child);
    }
    assert.equal(helper.baseDestroyed(), baseCount + 1);
    assert.equal(helper.derivedDestroyed(), derivedCount + 1);
    console.log("Emscripten Binder inheritance, pointer identity and disposal pass");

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
