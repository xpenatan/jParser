async function smokeTest() {
    const library = await jpOpen("testlib");
    if (library._jp_testlib_v1_samplevalue_multiply_pII(6, 7) !== 42) {
        throw new Error("Unexpected result from TestLib");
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
    await jpLoad();
    if (location.search === "?smoke") return smokeTest();
    if (document.documentElement.dataset.app === "js") {
        await script("application.js");
        launchApp([]);
    } else {
        await script("application.wasm-runtime.js");
        const app = await TeaVM.wasmGC.load("application.wasm");
        await app.exports.main([]);
    }
}

main().catch(error => {
    console.error("fail");
    console.error(error);
});
