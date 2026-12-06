package dev.testkit.gametest.ui;

import dev.testkit.gametest.mod.Mod;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/** 1205-ui-bugreport-content (bugrepfiles-1205): a saved report carries the selected AP3 route and Waypoint Routes file
 *  under configs/content/, a secret-named field in them redacted, and nothing else in that folder. */
final class BugRepContent1205Cases {
    private BugRepContent1205Cases() {
    }

    static void content(UiCase c) throws Exception {
        String probe = "bugrep-content-probe-" + System.nanoTime();
        String secret = "s3cr3t-" + System.nanoTime();
        Path ap3 = (Path) Mod.staticCall("ap3.Ap3Store", "file");
        Path wp = (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-waypointroutes-routes.json");
        Map<Path, byte[]> saved = new LinkedHashMap<>();
        for (Path p : new Path[]{ap3, wp}) {
            saved.put(p, Files.isRegularFile(p) ? Files.readAllBytes(p) : null);
            Files.createDirectories(p.getParent());
            Files.writeString(p, "{\"version\":2,\"note\":\"" + probe + "\",\"authToken\":\"" + secret + "\",\"chains\":{}}",
                    StandardCharsets.UTF_8);
        }
        Path dir = (Path) Mod.staticCall("util.ModPaths", "config", "bug-reports");
        try {
            long start = System.currentTimeMillis();
            Thread.sleep(1100); // the zip name carries a timestamp
            var s = BugReportMenu1122Cases.open(c, "bugreport content files");
            if (s == null) {
                return;
            }
            InvBatchCases.clickWidget(c, s, BugReportMenu1122Cases.button(c, s, "Save"));
            String status = BugReportMenu1122Cases.waitDone(c, s);
            BugReportMenu1122Cases.close(c);
            Path zip = BugReportMenu1122Cases.newest(dir, start);
            c.check(zip != null, "Save produced no new zip (" + status + ")");
            if (zip == null) {
                return;
            }
            Map<String, String> z = BugReportMenu1122Cases.unzip(Files.readAllBytes(zip));
            var content = z.keySet().stream().filter(n -> n.startsWith("configs/content/")).sorted().toList();
            c.note("configs/content/: " + content);
            String ap3Entry = "configs/content/" + ap3.getFileName(), wpEntry = "configs/content/" + wp.getFileName();
            c.check(z.getOrDefault(ap3Entry, "").contains(probe), "the zip lacks the selected AP3 route at " + ap3Entry);
            c.check(z.getOrDefault(wpEntry, "").contains(probe), "the zip lacks the Waypoint Routes file at " + wpEntry);
            c.check(z.values().stream().noneMatch(v -> v.contains(secret)), "a secret-named field reached the zip unredacted");
            c.check(content.stream().allMatch(n -> n.endsWith(".json") || n.equals("configs/content/notes.txt")),
                    "configs/content/ holds a non-route file: " + content);
            c.check(z.keySet().stream().noneMatch(n -> n.toLowerCase(java.util.Locale.ROOT).matches(".*(token|secret|apikey|api-key|password).*")),
                    "the zip holds a secret file: " + z.keySet());
        } finally {
            for (var e : saved.entrySet()) {
                if (e.getValue() == null) {
                    Files.deleteIfExists(e.getKey());
                } else {
                    Files.write(e.getKey(), e.getValue());
                }
            }
        }
    }
}
