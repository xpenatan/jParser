package com.github.xpenatan.jparser.builder;

import com.github.xpenatan.jparser.builder.tool.LibraryBackend;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;

/** Public entry point for one binding block and platform, including all its linkages. */
public record LibraryTask(LibraryBackend backend, String platform, String blockName, String name,
                          boolean generateTask, List<LibraryPlan.Request> requests) {
    public LibraryTask {
        requests = List.copyOf(requests);
    }

    public String group() {
        return "jparser_" + backend.getDirectory() + (backend == LibraryBackend.WEB ? "" : "_" + platform);
    }

    public String generateName() { return name + "_generate"; }

    public static String desktopName(String backend, String blockName) {
        return desktopName(backend, blockName, Builder.hostPlatform());
    }

    private static String desktopName(String backend, String blockName, String target) {
        String desktop = target.replace("x86_64", "x64").replace("aarch64", "arm64");
        return backend + "_" + desktop.replace('-', '_') + suffix(blockName);
    }

    private static String suffix(String blockName) {
        return "_" + LibraryTargets.blockName(blockName);
    }

    /** A missing selector includes every configured architecture. */
    public List<LibraryPlan.Request> select(String androidAbi, String iosTarget) {
        String target = switch (platform) {
            case "android" -> androidAbi == null ? null : "android-" + androidAbi;
            case "ios" -> iosTarget;
            default -> null;
        };
        if (target == null) return requests;
        var selected = requests.stream().filter(r -> r.platform().equals(target)).toList();
        if (selected.isEmpty()) throw new IllegalArgumentException("Unsupported target '" + target + "' for " + name
                + ". Available targets " + requests.stream().map(LibraryPlan.Request::platform).distinct().toList());
        return selected;
    }

    private record Key(LibraryBackend backend, String platform, String block) {
        String taskName() {
            if (backend == LibraryBackend.WEB) return "web_wasm" + suffix(block);
            return switch (platform) {
                case "android", "ios", "web" -> backend.getDirectory() + "_" + platform + suffix(block);
                default -> desktopName(backend.getDirectory(), block, platform);
            };
        }
    }

    static List<LibraryTask> resolve(List<LibraryPlan.Request> requests, LibraryTargets.Selection selection) {
        var groups = new LinkedHashMap<Key, List<LibraryPlan.Request>>();
        for (var request : requests) {
            // Mobile tasks aggregate ABIs. Desktop tasks retain the target architecture.
            String platform = request.mobile() ? request.platform().split("-", 2)[0] : request.platform();
            for (var backend : EnumSet.copyOf(request.backends())) {
                var key = new Key(backend, platform, request.blockName());
                groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(request);
            }
        }
        var names = new HashSet<String>();
        var tasks = new ArrayList<LibraryTask>();
        groups.forEach((key, inputs) -> {
            boolean generate = selection.generateTask(key.backend, key.block);
            var task = new LibraryTask(key.backend, key.platform.split("-", 2)[0], key.block, key.taskName(), generate, inputs);
            if (!names.add(task.name()) || generate && !names.add(task.generateName())) {
                throw new IllegalArgumentException("Conflicting binding task names near " + task.name()
                        + ". Choose a distinct block name that does not conflict with a _generate task.");
            }
            tasks.add(task);
        });
        return List.copyOf(tasks);
    }
}
