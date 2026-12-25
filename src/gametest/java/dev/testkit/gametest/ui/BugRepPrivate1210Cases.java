package dev.testkit.gametest.ui;

import dev.testkit.gametest.mod.Mod;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 1210-ui-bugreport-private: a saved report carries no friend, cached player name, teammate, history or id of the
 *  account a file was saved for, and still carries the settings around them. */
final class BugRepPrivate1210Cases {
    private BugRepPrivate1210Cases() {
    }

    static void privacy(UiCase c) throws Exception {
        String friend = "PrivFriendQx1", cached = "PrivCacheQx2", mate = "PrivMateQx3", viewed = "PrivViewQx4", note = "privnoteqx5";
        Map<String, String> plant = new LinkedHashMap<>();
        plant.put("killer560smod-friendslist.json", "{\"friends\":[{\"name\":\"" + friend + "\",\"note\":\"" + note + "\"}]}");
        plant.put("killer560smod-playernames.json", "{\"0f0e0d0c0b0a49388776655443322110\":\"" + cached + "\"}");
        plant.put("killer560smod-leapmenu.json", "{\"enabled\":true,\"lastRunParty\":[\"" + mate + "\"],\"lastRunClasses\":{\"" + mate
                + "\":\"MAGE\"},\"classPicks\":[{\"ign\":\"" + mate + "\",\"class\":\"MAGE\"}]}");
        plant.put("killer560smod-profileviewer.json", "{\"probeSetting\":7,\"recentViews\":[{\"name\":\"" + viewed + "\"}]}");
        String account = "0b5e3c1a-7d42-4f6b-9a10-5c2e8d7f4a31";
        plant.put("killer560smod-profit-trackers.json", "{\"probeSetting\":7,\"pickedAccount\":\"" + account + "\"}");
        plant.put("killer560smod-ahflip-relist-owed.json", "{\"uuid\":\"" + account + "\",\"unclaimed\":7,\"items\":{},\"paid\":{}}");
        plant.put("killer560smod-bazaarflip-held.json", "{\"uuid\":\"" + account + "\",\"held\":{\"PROBE_ITEM\":7},\"orders\":{}}");
        Map<Path, byte[]> saved = new LinkedHashMap<>();
        for (var e : plant.entrySet()) {
            Path p = (Path) Mod.staticCall("util.ModPaths", "config", e.getKey());
            saved.put(p, Files.isRegularFile(p) ? Files.readAllBytes(p) : null);
            Files.createDirectories(p.getParent());
            Files.writeString(p, e.getValue(), StandardCharsets.UTF_8);
        }
        Path dir = (Path) Mod.staticCall("util.ModPaths", "config", "bug-reports");
        try {
            long start = System.currentTimeMillis();
            Thread.sleep(1100); // the zip name carries a timestamp
            var s = BugReportMenu1122Cases.open(c, "bugreport");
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
            for (String secret : List.of(friend, cached, mate, viewed, note, account)) {
                var in = z.entrySet().stream().filter(e -> e.getValue().toLowerCase().contains(secret.toLowerCase()))
                        .map(Map.Entry::getKey).sorted().toList();
                c.check(in.isEmpty(), secret + " reached the zip in " + in);
            }
            String leap = z.getOrDefault("configs/killer560smod-leapmenu.json", "");
            c.check(leap.contains("\"enabled\": true") && leap.contains("<player1>") && leap.contains("MAGE"),
                    "leapmenu.json did not keep its settings with the teammate as <player1>: " + leap);
            String pv = z.getOrDefault("configs/killer560smod-profileviewer.json", "");
            c.check(pv.contains("\"probeSetting\": 7"), "profileviewer.json lost its settings: " + pv);
            for (var kept : Map.of("profit-trackers", "\"probeSetting\": 7", "ahflip-relist-owed", "\"unclaimed\": 7",
                    "bazaarflip-held", "\"PROBE_ITEM\": 7").entrySet()) {
                String json = z.getOrDefault("configs/killer560smod-" + kept.getKey() + ".json", "");
                c.check(json.contains(kept.getValue()), kept.getKey() + ".json lost its settings: " + json);
            }
            c.note("zip: " + z.size() + " entries, planted names absent");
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
