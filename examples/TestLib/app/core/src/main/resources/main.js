async function main() {
    const library = await jp_testlib();
    if (library._jp_testlib_v1_samplevalue_multiply_pII(6, 7) !== 42) {
        throw new Error("Unexpected result from TestLib");
    }
    console.log("pass");
}

main().catch(error => {
    console.error("fail");
    console.error(error);
});
