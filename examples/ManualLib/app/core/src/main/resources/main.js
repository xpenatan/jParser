async function smokeTest() {
    const library = await jpOpen("manual");
    if (library._jp_manual_v1_sum_pII(20, 22) !== 42) {
        throw new Error("Unexpected result from ManualLib");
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
