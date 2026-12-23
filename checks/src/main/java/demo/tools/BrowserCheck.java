package demo.tools;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.Route;
import com.sun.net.httpserver.SimpleFileServer;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

final class BrowserCheck {
    private BrowserCheck() {
    }

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args[1]).toAbsolutePath();
        var server = SimpleFileServer.createFileServer(new InetSocketAddress("127.0.0.1", 0), output, SimpleFileServer.OutputLevel.NONE);
        // jNative's Emscripten thread pool needs a cross-origin isolated page.
        server.createContext("/isolated/", SimpleFileServer.createFileHandler(output)).getFilters().add(
                com.sun.net.httpserver.Filter.beforeHandler("isolate", exchange -> {
                    exchange.getResponseHeaders().set("Cross-Origin-Opener-Policy", "same-origin");
                    exchange.getResponseHeaders().set("Cross-Origin-Embedder-Policy", "require-corp");
                }));
        server.createContext("/scripts/", SimpleFileServer.createFileHandler(output));
        server.start();
        try {
            run("http://127.0.0.1:" + server.getAddress().getPort() + (args[0].equals("cpp") ? "/isolated/" : "/") + "index.html", args[0], output.endsWith("shared"));
        } finally { server.stop(0); }
    }

    private static void run(String pageUrl, String target, boolean expectShared) {
        var launch = new BrowserType.LaunchOptions().setHeadless(true);
        String binary = System.getenv("JPARSER_BROWSER");
        if (binary != null) {
            launch.setExecutablePath(Path.of(binary));
        }
        try (Playwright playwright = Playwright.create();
             Browser browser = playwright.chromium().launch(launch)) {
            try (Page game = browser.newPage()) {
                if (target.equals("wasm")) observeTeaVMImports(game);
                var fetched = new HashSet<String>();
                game.onResponse(response -> {
                    String url = response.url();
                    if (response.ok()) fetched.add(url.substring(url.lastIndexOf('/') + 1));
                });
                check(game, pageUrl, true);
                if (!target.equals("cpp") && fetched.contains("label.wasm")) {
                    if (target.equals("wasm")) checkSharedMemory(game);
                    checkAutomaticLoading(browser, pageUrl, target, expectShared);
                    boolean shared = !fetched.contains("label.js");
                    boolean same = (boolean) game.evaluate("""
                        () => {
                            const {corelib, writer, reader, label} = globalThis.jpReadyModules;
                            if (![writer, reader].every(m => m.HEAP8.buffer === corelib.HEAP8.buffer))
                                throw Error("Writer or reader did not share the host heap");
                            return label.HEAP8.buffer === corelib.HEAP8.buffer;
                        }
                        """);
                    if (shared != expectShared || shared != same || fetched.contains("jparser.js")) throw new AssertionError("Wrong label role or extra loader " + fetched);
                }
                if (fetched.stream().noneMatch(name -> name.endsWith(".wasm") && !name.equals("application.wasm"))) {
                    throw new AssertionError("No Emscripten Wasm binary loaded for " + target + " among " + fetched);
                }
                if (target.equals("js") != fetched.contains("application.js") ||
                        target.equals("wasm") != fetched.contains("application.wasm")) {
                    throw new AssertionError("Unexpected TeaVM application for " + target + " among " + fetched);
                }
            }
            if (!target.equals("cpp")) {
                try (Page smoke = browser.newPage()) {
                    check(smoke, pageUrl + "?smoke", true);
                }
            }
            try (Page broken = browser.newPage()) {
                // Keep the handwritten entry point and withhold its native payload.
                broken.route("**/*.wasm", route -> {
                    String url = route.request().url();
                    if (url.endsWith("/application.wasm")) route.resume();
                    else route.abort();
                });
                check(broken, pageUrl, false);
            }
        }
    }

    // Start directly from TeaVM with the same scripts/ layout as gdx-teavm.
    // Only the binding JARs can describe the modules on this page.
    private static void checkAutomaticLoading(Browser browser, String pageUrl, String target, boolean expectShared) {
        try (Page page = browser.newPage()) {
            String start = target.equals("wasm")
                    ? "<script src='application.wasm-runtime.js'></script><script>TeaVM.wasmGC.load('application.wasm').then(app => app.exports.main([]))</script>"
                    : "<script src='application.js'></script><script>launchApp([])</script>";
            page.route("**/index.html", route -> route.fulfill(new Route.FulfillOptions()
                    .setContentType("text/html").setBody("<!doctype html><link rel='icon' href='data:,'>" + start)));
            var requests = new ArrayList<String>();
            page.onRequest(request -> requests.add(request.url()));
            check(page, pageUrl, true);
            boolean shared = (boolean) page.evaluate("() => jpReadyModules.label.HEAP8.buffer === jpReadyModules.corelib.HEAP8.buffer");
            if (shared != expectShared || requests.stream().filter(url -> url.endsWith("/scripts/label.wasm")).count() != 1) {
                throw new AssertionError("Wrong automatic classifier or duplicate side download " + requests);
            }
        }
    }

    // Observe the memory the browser actually instantiates, independently of the binding's domain IDs.
    private static void observeTeaVMImports(Page page) {
        page.addInitScript("""
                for (const key of ["instantiate", "instantiateStreaming"]) {
                    const instantiate = WebAssembly[key];
                    WebAssembly[key] = function(module, imports, ...args) {
                        if (imports?.teavmMemory) {
                            const memory = imports.env.memory;
                            window.teaImports = { memory, initial: memory.buffer.byteLength };
                        }
                        return Reflect.apply(instantiate, this, [module, imports, ...args]);
                    };
                }
                """);
    }

    private static void checkSharedMemory(Page page) {
        page.evaluate("""
                () => {
                    const host = jpReadyModules.corelib;
                    const native = host.wasmExports;
                    const tea = window.teaImports;
                    if (!tea || tea.memory !== native.memory || tea.memory.buffer !== host.HEAP8.buffer)
                        throw Error("Corelib did not import TeaVM's WebAssembly.Memory");
                    if (tea.memory.buffer.byteLength <= tea.initial)
                        throw Error("The direct buffer did not grow the shared memory");

                    // Force native heap expansion while a live Java allocation spans the same memory.
                    const app = globalThis.jpTeaVM;
                    const size = 4 * 1024 * 1024;
                    const direct = app.reserve(size);
                    host.jpRefresh();
                    const block = native.malloc(size);
                    if (!direct || !block || Math.abs(direct - block) < size)
                        throw Error("Overlapping native and Java allocations");
                    host.HEAP8.fill(37, direct, direct + size);
                    host.HEAP8.fill(41, block, block + size);
                    const large = app.reserve(tea.memory.buffer.byteLength);
                    host.jpRefresh();
                    if (!large || host.HEAP8.buffer !== tea.memory.buffer
                            || host.HEAP8[direct] !== 37 || host.HEAP8[direct + size - 1] !== 37
                            || host.HEAP8[block] !== 41 || host.HEAP8[block + size - 1] !== 41)
                        throw Error("Lost native or Java allocation during growth");
                    native.free(block);
                }
                """);
        System.out.println("TeaVM Wasm GC and corelib retain disjoint allocations in the same WebAssembly.Memory");
    }

    private static void check(Page page, String url, boolean expectPass) {
        var messages = new ArrayList<String>();
        var errors = new ArrayList<String>();
        page.onConsoleMessage(message -> messages.add(message.text()));
        page.onPageError(errors::add);
        page.navigate(url);
        try {
            page.waitForCondition(() -> messages.contains("pass") || messages.contains("fail") || !errors.isEmpty());
        } catch (com.microsoft.playwright.TimeoutError timeout) {
            throw new AssertionError("No console result. Messages: " + messages + ", errors: " + errors, timeout);
        }
        if (expectPass ? !messages.equals(List.of("pass")) || !errors.isEmpty()
                       : !messages.contains("fail") || messages.contains("pass")) {
            throw new AssertionError("Unexpected console result. Messages: " + messages + ", errors: " + errors);
        }
        System.out.println((url.endsWith("?smoke") ? "Direct JavaScript" : "Browser app") +
                (expectPass ? " reported pass" : " reported fail for missing native library"));
    }
}
