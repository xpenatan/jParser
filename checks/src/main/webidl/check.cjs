const assert = require("node:assert/strict");
const createModule = require(process.argv[2]);

function checkNamedCallbacks(m, child) {
    const driver = new m.CallbackDriver();
    const cb = new m.CallbackClassImpl();
    const manual = new m.CallbackClassManualImpl();
    const partial = new m.DefaultCallbackClassImpl();
    const provider = new m.CallbackProviderImpl();
    const failure = new m.CallbackExceptionManualImpl();
    const address = m.getPointer(child);
    const calls = [];
    const common = {
        onVoidCallback(value, other) {
            calls.push("ref");
            assert.equal(value, address);
            assert.equal(other, 0);
        },
        onBoolCallback(value) { calls.push("bool"); assert.equal(value, 0); return true; },
        onIntCallback(a, b) { calls.push("int"); assert.deepEqual([a, b], [10, 20]); return a + b; },
        onFloatCallback(a, b) { calls.push("float"); return a - b; },
        onStringCallback(text) { calls.push("C"); assert.equal(m.UTF8ToString(text), "Café"); }
    };
    try {
        assert.throws(() => driver.dispatch(cb, child), /must implement all functions/);
        Object.assign(cb, common);
        Object.assign(manual, common);
        cb.onStdStringCallback = pointer => {
            calls.push("native");
            const text = m.wrapPointer(pointer, m.NativeText);
            assert.deepEqual(Array.from({length: text.size()}, (_, i) => text.at(i)), [...Buffer.from("x\0β")]);
        };
        cb.onUnsignedIntCallback = value => { calls.push("uint"); assert.equal(value >>> 0, 0xfedcba98); return value + 3; };
        cb.onUnsignedShortCallback = value => { calls.push("ushort"); assert.equal(value, 0x8123); return value + 5; };
        cb.onEnumParamCallback = value => { calls.push("enum"); assert.equal(value, m.TEST_SECOND); };
        cb.onEnumReturnCallback = value => { calls.push("return"); assert.equal(value, m.TEST_FIRST); return m.TEST_DEFAULT; };
        cb.onAnyCallback_1 = pointer => { calls.push("ptr"); assert.equal(pointer, address); };
        cb.onAnyCallback_2 = (pointer, offset) => { calls.push("ptr+int"); assert.deepEqual([pointer, offset], [address, 17]); };
        const five = ["ref", "bool", "int", "float", "C"];
        assert.equal(m.castObject(cb, m.CallbackClass).addInt(6, 7), 13);
        assert.equal(driver.dispatchAll(cb, child), 30);
        assert.deepEqual(calls.splice(0), [...five, "native", "uint", "ushort", "enum", "return", "ptr", "ptr+int"]);
        assert.equal(driver.dispatchManual(manual, child), 30);
        assert.deepEqual(calls.splice(0), five);
        assert.equal(driver.dispatchDefault(), 48);
        partial.onIntCallback = (a, b) => a * b;
        assert.equal(driver.dispatchPartial(partial), 218);
        provider.provide = requested => { assert.equal(requested, address); return address; };
        assert.equal(driver.dispatchProvider(provider, child), 20);
        failure.callJava = input => {
            if (input < 0) throw new Error("controlled failure");
            return input + 1;
        };
        assert.throws(() => driver.dispatchException(failure, -1), /controlled failure/);
        assert.equal(driver.dispatchException(failure, 7), 8);
        driver.setPrimary(cb);
        assert.equal(driver.activeRegistrations(), 1);
        assert.equal(driver.dispatchRetained(child), 30);
        assert.deepEqual(calls.splice(0), five.slice(0, 3));
    } finally {
        driver.setPrimary(0);
        assert.equal(driver.activeRegistrations(), 0);
        for (const object of [driver, cb, manual, partial, provider, failure]) m.destroy(object);
    }
    console.log("Emscripten Binder 12 virtuals, 5 manual callbacks, defaults, provider and recovery pass");
}

function checkFields(m) {
    const fields = new m.FieldTest();
    const mixed = new m.FieldTest(7, [3, 5, 99], [2, -1, 8], 2);
    const value = new m.SampleValue(19, 0);
    const array = new m.ValueArray();
    const text = new m.NativeText();
    const memory = m._malloc(32);
    assert.ok(memory);
    try {
        assert.equal(fields.initial, 0);
        assert.equal(mixed.initial, 8);
        assert.equal(fields.limit, 2);
        assert.equal(fields.set_initial, undefined);
        assert.equal(fields.set_limit, undefined);
        fields.enabled = false;
        fields.ratio = -0.25;
        fields.distance = 1.0000000000000002;
        assert.deepEqual([fields.enabled, fields.ratio, fields.distance], [false, -0.25, 1.0000000000000002]);
        for (const byte of Buffer.from("a\0β")) text.append(byte);
        fields.title = text;
        assert.equal(fields.title.size(), 4);
        assert.equal(fields.join("a\0b", -2, "β"), "a-2β");
        fields.point = value;
        fields.link = value;
        fields.opaque = m.getPointer(value);
        fields.wrapped = m.wrapPointer(fields.opaque, m.VoidPtr);
        assert.equal(typeof fields.opaque, "number");
        assert.ok(fields.wrapped instanceof m.VoidPtr);
        assert.equal(m.getPointer(fields.wrapped), fields.opaque);
        value.number = 20;
        assert.equal(fields.point.number, 19);
        assert.equal(fields.link.number, 20);
        fields.link = m.NULL;
        assert.equal(m.getPointer(fields.link), 0);
        fields.mutate(42);
        assert.ok(fields.enabled);
        assert.equal(fields.reference().number, 42);
        assert.ok(m.compare(fields.constPointer(), fields.reference()));
        fields.set_bytes(0, -128);
        fields.set_weights(1, -2.5);
        fields.set_flags(1, true);
        assert.deepEqual([fields.get_bytes(0), fields.get_weights(1), fields.get_flags(1)], [-128, -2.5, true]);
        fields.set_points(1, value);
        fields.set_links(0, value);
        value.number = 33;
        assert.equal(fields.get_points(1).number, 20);
        assert.ok(m.compare(fields.get_links(0), value));
        assert.equal(m.getPointer(fields.get_links(1)), 0);
        for (const index of [-1, 2]) {
            assert.throws(() => fields.get_links(index));
            assert.throws(() => fields.set_points(index, value));
        }
        assert.equal(fields.get_points(1).number, 20);
        array.pointerAt(1).number = 93;
        assert.equal(array.at(1).number, 93);

        const i = memory / 4;
        m.HEAP32.set([m.getPointer(value), 0, m.getPointer(value)], i);
        assert.equal(fields.sumPointers(memory, 3), 66);
        m.HEAPF32.set([2, -1, 8], i);
        fields.mixArrays([3, 5, 99], memory, 2);
        assert.deepEqual([...m.HEAPF32.subarray(i, i + 3)], [5, 4, 8]);
        fields.updateBytes(memory, 16, 17);
        fields.updateShorts(memory + 2, 2, 0x1234);
        assert.equal(m.HEAP16[memory / 2 + 1], 0x1234);
        assert.equal(m.HEAP8[memory + 6], 17);
        fields.updateInts(memory + 4, 1, 0x11223344);
        assert.equal(m.HEAP32[i + 1], 0x11223344);
        fields.updateFloats(memory + 4, 2, 1.5);
        assert.equal(m.HEAPF32[i + 2], 1.5);
        assert.equal(m.HEAP8[memory + 12], 17);
        m.HEAP8.set([1, 0, 0], memory);
        fields.flipFlags(memory, 2);
        assert.deepEqual([...m.HEAP8.subarray(memory, memory + 3)], [0, 1, 0]);
        console.log("Emscripten Binder fields, mixed constructors, pointers and raw buffers pass");
    } finally {
        m._free(memory);
        for (const object of [fields, mixed, array, value, text]) m.destroy(object);
    }
}

async function check() {
    const module = await createModule();
    checkFields(module);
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
        checkNamedCallbacks(module, child);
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
    const scalar = module.ScalarMethods.prototype;
    assert.equal(scalar.signedByte(-128), -128);
    assert.equal(scalar.octetBits(255), 255);
    assert.equal(scalar.signedShort(-32768), -32768);
    assert.equal(scalar.shortBits(65535), 65535);
    assert.equal(scalar.signedInt(-2147483648), -2147483648);
    assert.equal(scalar.intBits(0xffffffff) >>> 0, 0xffffffff);
    assert.equal(scalar.signedLong(-0x8000000000000000n), -0x8000000000000000n);
    assert.equal(BigInt.asUintN(64, scalar.longBits(0xffffffffffffffffn)), 0xffffffffffffffffn);
    assert.equal(scalar.select(8), 7);
    assert.equal(scalar.selectDouble(8), 8.25);

    const item = new module.SampleValue(35);
    const items = new module.NativeObjects_SampleValue();
    try {
        const other = new module.SampleValue(2, 0);
        // Binder reuses [Value] result storage on the next call.
        const copy = new module.SampleValue(item.plus(other).number, 0);
        try {
            other.number = 3;
            assert.equal(item.plus(other).number, 45);
            assert.equal(copy.number, 44);
            assert.equal(item.adjusted(), 38);
            assert.equal(item.adjusted(8), 50);
            assert.equal(item.multiply(4), 12);
            assert.equal(item.multiply(4, 5), 20);
            assert.ok(module.compare(item.addInPlace(other), item));
            item.number = 42;
        } finally {
            module.destroy(copy);
            module.destroy(other);
        }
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
