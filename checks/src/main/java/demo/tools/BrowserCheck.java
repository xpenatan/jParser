package demo.tools;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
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
        server.start();
        try {
            run("http://127.0.0.1:" + server.getAddress().getPort() + (args[0].equals("cpp") ? "/isolated/" : "/") + "index.html", args[0]);
        } finally { server.stop(0); }
    }

    private static void run(String pageUrl, String target) {
        var launch = new BrowserType.LaunchOptions().setHeadless(true);
        String binary = System.getenv("JPARSER_BROWSER");
        if (binary != null) {
            launch.setExecutablePath(Path.of(binary));
        }
        try (Playwright playwright = Playwright.create();
             Browser browser = playwright.chromium().launch(launch)) {
            try (Page game = browser.newPage()) {
                var fetched = new HashSet<String>();
                game.onResponse(response -> {
                    String url = response.url();
                    if (response.ok()) fetched.add(url.substring(url.lastIndexOf('/') + 1));
                });
                check(game, pageUrl, true);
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
