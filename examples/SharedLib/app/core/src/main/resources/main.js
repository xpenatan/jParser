async function main() {
    const [core, label] = await Promise.all([jp_corelib(), jp_label()]);
    const writer = await extensionFingerprint(core, "writer");
    const reader = await extensionFingerprint(core, "reader");
    if (!core._jp_corelib_v1_fingerprint() || !writer || !reader || !label._jp_label_v1_fingerprint()) {
        throw new Error("A SharedLib module returned an empty ABI fingerprint");
    }
    console.log("pass");
}

async function extensionFingerprint(core, name) {
    if (core.loadDynamicLibrary) {
        const symbols = {};
        await core.loadDynamicLibrary(name + ".wasm", { global: false, nodelete: true, loadAsync: true }, symbols);
        return symbols["jp_" + name + "_v1_fingerprint"]();
    }

    await new Promise((resolve, reject) => {
        const script = document.createElement("script");
        script.src = name + ".js";
        script.onload = resolve;
        script.onerror = () => reject(new Error("Could not load " + script.src));
        document.head.appendChild(script);
    });
    const library = await globalThis["jp_" + name]();
    return library["_jp_" + name + "_v1_fingerprint"]();
}

main().catch(error => {
    console.error("fail");
    console.error(error);
});
