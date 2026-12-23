async function smokeTest() {
    for (const name of ["writer", "reader", "corelib", "label"]) {
        const library = await jpOpen(name);
        if (!library["_jp_" + name + "_v1_fingerprint"]()) throw new Error(name + " has no ABI fingerprint");
    }
    console.log("pass");
}

function script(file) {
    return new Promise((resolve, reject) => {
        const element = document.createElement("script");
        element.onload = resolve;
        element.onerror = () => reject(new Error("Missing " + file));
        element.src = file;
        document.head.appendChild(element);
    });
}

async function main() {
    if (location.search === "?smoke") {
        await jpLoad();
        return smokeTest();
    }
    if (document.documentElement.dataset.app === "js") {
        await jpLoad();
        await script("application.js");
        launchApp([]);
    } else {
        await script("application.wasm-runtime.js");
        const app = await jpLoadWasmGC("application.wasm");
        await app.exports.main([]);
    }
}

main().catch(error => {
    console.error("fail");
    console.error(error);
});
