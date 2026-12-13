async function main() {
    const library = await jp_manual();
    if (library._jp_manual_v1_sum_pII(20, 22) !== 42) {
        throw new Error("Unexpected result from ManualLib");
    }
    console.log("pass");
}

main().catch(error => {
    console.error("fail");
    console.error(error);
});
