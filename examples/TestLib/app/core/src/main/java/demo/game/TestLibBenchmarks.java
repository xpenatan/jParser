package demo.game;

import demo.game.scenarios.NamedCallbacks;
import demo.testlib.*;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.function.IntSupplier;

/** Desktop-only measurements. The normal game and CI never run timed loops. */
public final class TestLibBenchmarks {
    private static final int WARMUP = 5;
    private static final int SAMPLES = 21;
    private static final int CALLS = 10_000;
    public interface Downcalls {
        int handleCount();
        IntSupplier read(ValueView view, boolean critical);
    }

    private final Downcalls downcalls;
    private final String backend;
    private final String scenario;
    private final StringBuilder rows = new StringBuilder();

    private TestLibBenchmarks(String backend, String scenario, Downcalls downcalls) {
        this.downcalls = downcalls;
        this.backend = backend;
        this.scenario = scenario;
    }

    public static void run(String backend, String[] args, Downcalls downcalls) throws IOException {
        if (args.length != 2 || !args[0].equals("--benchmark"))
            throw new IllegalArgumentException("Use --benchmark all or a scenario name");
        new TestLibBenchmarks(backend, args[1], downcalls).run();
    }

    private boolean selected(String name) { return scenario.equals("all") || scenario.equals(name); }

    private void run() throws IOException {
        long start = System.nanoTime();
        var api = new TestLib();
        long loaded = System.nanoTime();
        var object = api.createMethodTest(42);
        try {
            var view = object.view();
            if (view.read() != 42) throw new AssertionError("read");
            long ready = System.nanoTime();
            if (selected("startup")) {
                row("load", 1, 1, loaded-start, loaded-start, 0, -1);
                row("first_read_with_setup", 1, 1, ready-loaded, ready-loaded, 42, -1);
            }
            if (selected("throughput")) {
                measure("read", CALLS, view::read);
                if (downcalls != null) {
                    measure("ordinary_handle", CALLS, downcalls.read(view, false));
                    measure("critical_handle", CALLS, downcalls.read(view, true));
                }
                measure("value", CALLS, object::value);
                var field = api.createSampleValue(1);
                try {
                    measure("set_get", CALLS, () -> { field.setNumber(5); return field.getNumber(); });
                } finally {
                    field.dispose();
                }
            }
            if (selected("enum")) {
                measure("enum", CALLS, () -> object.changeMode(TestMode.Reading).getValue());
                var value = api.createEnumTest(TestMode.Disabled);
                try {
                    measure("enum_attribute", CALLS, () -> {
                        value.setMode(TestMode.Reading);
                        return value.getMode().getValue();
                    });
                } finally {
                    value.dispose();
                }
            }
            if (selected("fps") || scenario.equals("fps-interactive")) {
                do {
                    measure("frame", CALLS, view::read);
                    if (!scenario.equals("fps-interactive") || System.console() == null) break;
                } while ("y".equalsIgnoreCase(System.console().readLine("Another sample? [y/N] ")));
            }
        } finally {
            object.dispose();
        }
        if (selected("buffers")) {
            for (int size : new int[]{64, 4096, 65536}) {
                var data = ByteBuffer.allocateDirect(size + 8).position(4).limit(size + 4).slice();
                measure("paint_" + size, 100, () -> { api.paintBytes(data); return data.get(0) + data.get(size-1); });
                measure("copy_" + size, 100, () -> { api.paintCopy(data); return data.get(0) + data.get(size-1); });
            }
        }
        if (selected("strings")) {
            var text = api.createTextProbe();
            try {
                String value = "test-α";
                if (!value.equals(text.echoText(value)) || !value.equals(text.echoCopy(value)))
                    throw new AssertionError("UTF-8 round trip");
                measure("echo", 500, () -> text.echoText(value).hashCode());
                measure("echo_copy", 500, () -> text.echoCopy(value).hashCode());
            } finally {
                text.dispose();
            }
        }
        if (selected("callbacks")) {
            var cb = api.createCallbackTest();
            try {
                IntCallback sum = Integer::sum;
                measure("registration", 100, () -> { cb.setIntCallback(sum); cb.setIntCallback(null); return 1; });
                cb.setIntCallback(sum);
                measure("invoke", 500, () -> cb.callInt(1, 2));
                var child = api.createTestDerived(10);
                try {
                    measure("multi_method", 25, NamedCallbacks.benchmark(api, child));
                } finally {
                    child.dispose();
                }
            } finally {
                cb.dispose();
            }
        }
        if (rows.isEmpty()) throw new IllegalArgumentException("Unknown benchmark " + scenario);
        String header = "backend,jdk,arch,native_build,handles,scenario,calls,warmup,samples,median_ns,p95_ns,median_java_bytes,checksum\n";
        var output = Files.createDirectories(Path.of("build", "benchmarks")).resolve(backend + "-" + scenario + ".csv");
        Files.writeString(output, header + rows);
        System.out.print(header + rows);
        System.out.println("pass");
    }

    private void measure(String name, int count, IntSupplier op) {
        long[] times = new long[SAMPLES];
        long[] allocations = new long[SAMPLES];
        var bean = java.lang.management.ManagementFactory.getThreadMXBean();
        var counter = bean instanceof com.sun.management.ThreadMXBean t && t.isThreadAllocatedMemoryEnabled() ? t : null;
        long checksum = 0;
        for (int round = -WARMUP; round < times.length; round++) {
            long before = counter == null ? 0 : counter.getCurrentThreadAllocatedBytes();
            long start = System.nanoTime();
            long sum = 0;
            for (int i = 0; i < count; i++) sum += op.getAsInt();
            long elapsed = System.nanoTime()-start;
            if (round >= 0) {
                times[round] = elapsed;
                allocations[round] = counter == null ? -1 : counter.getCurrentThreadAllocatedBytes() - before;
            }
            if (round > -WARMUP && sum != checksum) throw new AssertionError("Unstable " + name);
            checksum = sum;
        }
        Arrays.sort(times);
        Arrays.sort(allocations);
        row(name, count, SAMPLES, times[SAMPLES/2], times[(SAMPLES*95-1)/100], checksum, allocations[SAMPLES/2]);
    }

    private void row(String name, int calls, int samples, long median, long p95, long checksum, long bytes) {
        rows.append(backend).append(',').append(Runtime.version()).append(',').append(System.getProperty("os.arch"))
                .append(',').append(System.getenv().getOrDefault("TESTLIB_NATIVE_BUILD", "unspecified").replace(',', ' '))
                .append(',').append(downcalls == null ? 0 : downcalls.handleCount())
                .append(',').append(name).append(',').append(calls).append(',').append(samples == 1 ? 0 : WARMUP).append(',').append(samples)
                .append(',').append(median).append(',').append(p95).append(',').append(bytes).append(',').append(checksum).append('\n');
        if (name.equals("frame")) System.out.println("Median frames/s " + 1e9/median);
    }
}
