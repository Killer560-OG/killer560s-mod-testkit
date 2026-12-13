package dev.testkit.gametest.ui;

import dev.testkit.gametest.mod.Mod;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/** 1205-ui-bugreport-content (bugrepfiles-1205): a saved report carries all five selected player-built files (AP3 route,
 *  Breaker Aura config, Auto Routes, Waypoint Routes, etherwarp waypoints) under configs/content/, also when two share a
 *  file name, a secret-named field in them redacted, and no unselected route. */
final class BugRepContent1205Cases {
    private BugRepContent1205Cases() {
    }

    static void content(UiCase c) throws Exception {
        String probe = "bugrep-content-probe-" + System.nanoTime();
        String secret = "s3cr3t-" + System.nanoTime();
        Path ap3 = (Path) Mod.staticCall("ap3.Ap3Store", "file");
        Path wp = (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-waypointroutes-routes.json");
        Map<String, Path> kinds = new LinkedHashMap<>();
        kinds.put("AP3 route", ap3);
        kinds.put("Breaker Aura config", (Path) Mod.staticCall("dungeonextras.BreakerAuraStore", "file"));
        kinds.put("Auto Routes", (Path) Mod.staticCall("autoroutes.RouteStore", "routesFile"));
        kinds.put("Waypoint Routes", wp);
        kinds.put("etherwarp waypoints", (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-etherwarp-waypoints.json"));
        Path unselected = ap3.resolveSibling("bugrep-unselected-probe.json");
        Map<Path, byte[]> saved = new LinkedHashMap<>();
        Map<String, Path> plant = new LinkedHashMap<>(kinds);
        plant.put("unselected", unselected);
        for (var e : plant.entrySet()) {
            Path p = e.getValue();
            saved.put(p, Files.isRegularFile(p) ? Files.readAllBytes(p) : null);
            Files.createDirectories(p.getParent());
            Files.writeString(p, "{\"version\":2,\"note\":\"" + probe + " " + e.getKey() + "!\",\"authToken\":\"" + secret + "\",\"chains\":{}}",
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
            java.util.Set<String> holders = new java.util.HashSet<>();
            for (String kind : kinds.keySet()) {
                var in = content.stream().filter(n -> z.get(n).contains(probe + " " + kind + "!")).toList();
                c.check(in.size() == 1, "the zip lacks the selected " + kind + " file (" + kinds.get(kind).getFileName() + "): entries holding it " + in);
                holders.addAll(in);
            }
            c.check(holders.size() == kinds.size(), "the five files are not five entries: " + holders);
            c.check(z.values().stream().noneMatch(v -> v.contains(probe + " unselected!")), "an unselected AP3 route reached the zip");
            c.check(z.values().stream().noneMatch(v -> v.contains(secret)), "a secret-named field reached the zip unredacted");
            c.check(content.stream().allMatch(n -> n.endsWith(".json") || n.equals("configs/content/notes.txt")),
                    "configs/content/ holds a non-route file: " + content);
            // Dungeon-secret settings files carry the word without holding one.
            c.check(z.keySet().stream().noneMatch(n -> n.toLowerCase(java.util.Locale.ROOT)
                    .replaceAll("autosecret|leftclicksecrets|secretwaypoints|secrettriggerbot|secrets", "")
                    .matches(".*(token|secret|apikey|api-key|password).*")),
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
