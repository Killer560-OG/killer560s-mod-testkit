package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Mod branch room-scan-consumers-1222: the world scan behind the dungeon rooms runs only while a feature asks for it, and
 * features that read the rooms never asked, so with the Dungeon Map and every solver off they found no rooms on Hypixel.
 * The sim publishes its floor instead of being scanned, so no sim case could show it. In the cheat jar the insta-clear
 * recorder always scans; these cases take it (and any other consumer left on) out of the list to stand for a legit jar.
 * <ul>
 *   <li>1222-hx-roomscan-readers: every such feature has a scan consumer that is on exactly while the feature reads rooms, and
 *       with all of them and the map features off nothing but the recorder asks (Predictive Rooms ships on and is drawn on the
 *       two maps only).</li>
 *   <li>1222-hx-roomscan-secretshud: with no consumer on, a room column he stands on is not read; the Secrets HUD alone
 *       starts the scan, the room is identified and the HUD shows its total, and switched off the scan stops again.</li>
 * </ul>
 * Names: 1222-hx-roomscan-readers, 1222-hx-roomscan-secretshud.
 */
final class HxRoomScan1222Cases {

    private static final String MAP = "livemap.LiveMapFeature";
    private static final String DB = "roomdatabase.RoomDatabase";
    private static final String ALERTS = "dungeonalerts.DungeonAlertsConfig";
    private static final String ESP = "mobesp.MobEspConfig";
    private static final int TX = 10;
    private static final int TZ = 10;
    private static final int TOP = 100;

    private HxRoomScan1222Cases() {
    }

    static void register(Session s) {
        s.test("1222-hx-roomscan-readers", HxRoomScan1222Cases::readers);
        s.test("1222-hx-roomscan-secretshud", HxRoomScan1222Cases::secretsHud);
    }

    /** One feature's way of reading rooms: its consumer, and what switches it on (undone by the returned restore). */
    private record Row(String consumer, String what, java.util.function.Supplier<Runnable> on) {
    }

    private static void readers(Session c) {
        List<Row> rows = List.of(
                new Row("BloodRush", "Blood Rush Helper", () -> set("bloodrush.BloodRushConfig", "enabled", true)),
                new Row("BloodRushSplits", "Blood Rush Splits", () -> both(set("splittimers.BloodRushSplitsConfig", "enabled", true),
                        set("splittimers.SplitTimersConfig", "enabled", true))),
                new Row("InstaClearWarning", "Insta Clear Warning", () -> set("instaclearwarning.InstaClearWarningConfig", "enabled", true)),
                new Row("MobHighlight", "Starred Mobs", () -> set(ESP, "starredMobs", true)),
                new Row("MobHighlight", "Hide Ghost Mobs", () -> set(ESP, "hideGhostMobs", true)),
                new Row("MobHighlight", "Fels", () -> set(ESP, "felSkulls", true)),
                new Row("MobHighlight", "Room Scoped bats", () -> both(set(ESP, "bats", true), set(ESP, "roomScoped", true))),
                new Row("DungeonAlerts", "Rare Room Alert", () -> set(ALERTS, "rareRoomAlert", true)),
                new Row("DungeonAlerts", "Room Alerts", () -> set(ALERTS, "roomAlertsEnabled", true)),
                new Row("DungeonAlerts", "Secret Sound", () -> set(ALERTS, "secretSoundEnabled", true)),
                new Row("SecretsHud", "Secrets HUD", () -> set("dungeoninfo.DungeonInfoConfig", "secretsHudEnabled", true)),
                new Row("RoomName", "Room Name HUD", () -> set("dungeonqol.DungeonQolConfig", "roomHud", true)),
                new Row("CreationCooldown", "Creation Cooldown, Only In Green Room", () -> {
                    Object ends = Mod.field("creationcooldown.CreationCooldownFeature", "endsAtMs");
                    Mod.setField("creationcooldown.CreationCooldownFeature", "endsAtMs", System.currentTimeMillis() + 20_000L);
                    Runnable cfg = both(set("creationcooldown.CreationCooldownConfig", "enabled", true),
                            set("creationcooldown.CreationCooldownConfig", "onlyInGreenRoom", true));
                    return both(cfg, () -> Mod.setField("creationcooldown.CreationCooldownFeature", "endsAtMs", ends));
                }),
                new Row("RunStats", "Run Stats", () -> both(set("runstats.RunStatsConfig", "enabled", true),
                        set("runstats.RunStatsConfig", "trackRooms", true))),
                new Row("RunSummary", "Run Summary", () -> set("runsummary.RunSummaryConfig", "enabled", true)),
                new Row("EtherwarpWaypoints", "Etherwarp Waypoints", () -> set("etherwarp.EtherwarpWaypointsConfig", "highlightBlocks", true)),
                new Row("LeapMap", "Leap Menu, Map in Clear", () -> both(set("spiritleap.SpiritLeapOverlayConfig", "enabled", true),
                        set("spiritleap.SpiritLeapOverlayConfig", "style",
                                Mod.enumValue("spiritleap.SpiritLeapOverlayConfig$LeapStyle", "MAP_IN_CLEAR")))),
                new Row("PartyData", "Party Dungeon Data in a party room", () -> {
                    Object state = Mod.field("relay.RelayClient", "state");
                    Object room = Mod.field("relay.RelayClient", "activeRoom");
                    Mod.setField("relay.RelayClient", "state", Mod.enumValue("relay.RelayClient$State", "CONNECTED"));
                    Mod.setField("relay.RelayClient", "activeRoom", "party:testkit");
                    Runnable cfg = both(set("partydata.PartyDataConfig", "shareEnabled", true),
                            both(set("interop.InteropConfig", "enabled", true), set("interop.InteropConfig", "relayData", true)));
                    return both(cfg, () -> {
                        Mod.setField("relay.RelayClient", "state", state);
                        Mod.setField("relay.RelayClient", "activeRoom", room);
                    });
                }),
                new Row("Bridge", "Odin Map socket connected", () -> {
                    Object odinMap = ((List<?>) Mod.staticCall("bridge.BridgeFeature", "adapters")).get(2);
                    Object status = Mod.field(odinMap, "status");
                    Mod.setField(odinMap, "status", Mod.enumValue("bridge.BridgeStatus", "CONNECTED"));
                    return () -> Mod.setField(odinMap, "status", status);
                }),
                new Row("ShareMaps", "a shared map wish", () -> {
                    Object any = Mod.field("shareextra.ShareExtra", "anyActive");
                    Object active = Mod.field("shareextra.ShareExtra", "active");
                    Map<String, Object> wish = new HashMap<>();
                    wish.put("dungeon-map", null);
                    Mod.setField("shareextra.ShareExtra", "active", wish);
                    Mod.setField("shareextra.ShareExtra", "anyActive", true);
                    return () -> {
                        Mod.setField("shareextra.ShareExtra", "anyActive", any);
                        Mod.setField("shareextra.ShareExtra", "active", active);
                    };
                }));
        try (Settings off = readersOff(c)) {
            // All in one client call: no tick runs while a row is on, so nothing else acts on it.
            List<String> bad = c.onClient(mc -> {
                List<String> out = new ArrayList<>();
                for (Row row : rows) {
                    BooleanSupplier asks = consumer(row.consumer());
                    if (asks == null) {
                        out.add(row.what() + " (no consumer " + row.consumer() + ")");
                        continue;
                    }
                    if (asks.getAsBoolean()) {
                        out.add(row.what() + " asks while it is off");
                    }
                    Runnable restore = row.on().get();
                    try {
                        if (!asks.getAsBoolean()) {
                            out.add(row.what() + " does not ask while it is on");
                        }
                    } finally {
                        restore.run();
                    }
                }
                return out;
            });
            String idle = c.onClient(mc -> (String) Mod.staticCall(MAP, "scanConsumers"));
            c.check(bad.isEmpty(), bad.size() + " of " + rows.size() + " readers wrong: " + bad + "; asking with all off: " + idle);
            c.check(idle.isEmpty() || "InstaClear".equals(idle), "with no feature that reads rooms on, the scan is still asked for by: " + idle);
            c.note(rows.size() + " readers ask exactly while on; with all off: '" + idle + "'");
        }
    }

    private static void secretsHud(Session c) {
        int wx = -185 + TX * 16;
        int wz = -185 + TZ * 16;
        int idx = TX + TZ * 11;
        BlockPos probe = new BlockPos(wx, 70, wz);
        String me = self(c);
        Object dbBefore = null;
        List<Object> removed = new ArrayList<>();
        try (Settings off = readersOff(c)) {
            run(c, () -> Mod.staticCall("secrets.DungeonRun", "resetForTest"));
            hub(c);
            HxRejoin1111Cases.awayAndBack(c, -419.5, 151, -419.5);
            c.server().command("forceload add " + (wx - 3) + " " + (wz - 3) + " " + (wx + 3) + " " + (wz + 3));
            c.server().command(String.format("fill %d %d %d %d 255 %d air", wx - 2, TOP + 1, wz - 2, wx + 2, wz + 2));
            c.server().command(String.format("fill %d %d %d %d %d %d stone", wx - 2, TOP, wz - 2, wx + 2, TOP, wz + 2));
            c.server().command(String.format("fill %d 12 %d %d %d %d stone", wx, wz, wx, TOP, wz));
            run(c, () -> Mod.staticCall("secrets.DungeonRun", "resetForTest"));
            // The consumers still on (the cheat jar's recorder) leave the list: what is left is a legit jar with no map.
            c.onClient(mc -> {
                List<Object> list = consumers();
                for (Object rec : List.copyOf(list)) {
                    if (((BooleanSupplier) Mod.field(rec, "on")).getAsBoolean()) {
                        removed.add(rec);
                        list.remove(rec);
                    }
                }
                return null;
            });
            dungeon(c);
            c.check(dev.testkit.gametest.Scenario.ensureRoomDatabase(c.ctx()) > 0, "no saved room database to copy in");
            int core = (Integer) Mod.staticCall(DB, "coreOfColumn",
                    (java.util.function.IntFunction<String>) y -> y <= TOP ? "minecraft:stone" : "minecraft:air");
            Object trap = ((Map<?, ?>) Mod.field(DB, "byName")).get("Old Trap");
            c.check(trap != null, "the room database has no Old Trap");
            dbBefore = Mod.field(DB, "byCoreHash");
            Map<Object, Object> db = new HashMap<>((Map<?, ?>) dbBefore);
            db.put(core, trap);
            Object dbFinal = db;
            run(c, () -> Mod.setField(DB, "byCoreHash", dbFinal));

            c.waitUntil("the scan idle with nothing asking", mc -> "no feature needs the scan".equals(Mod.field(MAP, "loggedScanState")), 100);
            c.server().command(String.format(java.util.Locale.ROOT, "tp %s %.1f %d %.1f", me, wx + 0.5, TOP + 1, wz + 0.5));
            c.waitUntil("the room's chunk on the client", mc -> mc.level != null && mc.level.isLoaded(probe), 300);
            long passBefore = c.onClient(mc -> (Long) Mod.field(MAP, "lastScanAtMs"));
            c.ctx().waitTicks(30);
            c.check(c.onClient(mc -> entryOf(idx)) == null && c.onClient(mc -> (Long) Mod.field(MAP, "lastScanAtMs")) == passBefore,
                    "the world was scanned with no feature asking for the rooms");

            int secrets = c.onClient(mc -> (Integer) Mod.field(trap, "secrets"));
            try (Settings on = new Settings(c).with("dungeoninfo.DungeonInfoConfig", "SecretsHudEnabled", true)) {
                String line = "";
                for (int i = 0; i < 100 && !line.endsWith("/" + secrets); i++) {
                    c.ctx().waitTicks(1);
                    line = c.onClient(mc -> String.valueOf(Mod.staticCall("dungeoninfo.DungeonInfoFeature$SecretsHudElement", "line")));
                }
                String state = c.onClient(mc -> (String) Mod.field(MAP, "loggedScanState"));
                c.check(line.endsWith("/" + secrets), "the Secrets HUD alone shows '" + line + "' on an Old Trap floor of " + secrets
                        + " secrets (scan state: " + state + ")");
                c.check("scanning".equals(state), "the Secrets HUD is on and the scan state is " + state);
                c.note("Secrets HUD alone: '" + line + "', scan state " + state);
            }
            c.waitUntil("the scan idle again once the HUD is off", mc -> "no feature needs the scan".equals(Mod.field(MAP, "loggedScanState")), 40);
        } finally {
            Object dbRestore = dbBefore;
            run(c, () -> {
                consumers().addAll(removed);
                if (dbRestore != null) {
                    Mod.setField(DB, "byCoreHash", dbRestore);
                }
            });
            c.server().command(String.format(java.util.Locale.ROOT, "tp %s -419.5 151 -419.5", me));
            c.server().command("forceload remove all");
            hub(c);
        }
    }

    /** Every feature that reads the rooms off, the map features and the solvers included. */
    private static Settings readersOff(Session c) {
        Settings s = new Settings(c);
        Map<String, List<String>> off = new LinkedHashMap<>();
        for (String solver : List.of("Boulder", "Quiz", "IceFill", "TicTacToe", "TeleportMaze", "IcePath", "Weirdos", "Water", "Beams", "Blaze")) {
            off.put("puzzlesolvers." + solver + "SolverConfig", List.of("enabled"));
        }
        off.put("livemap.LiveMapConfig", List.of("enabled", "interactiveMapEnabled"));
        off.put("witherdoors.WitherDoorsConfig", List.of("enabled"));
        off.put("secretwaypoints.SecretWaypointsConfig", List.of("enabled", "communityRoutes"));
        off.put("bloodrush.BloodRushConfig", List.of("enabled"));
        off.put("splittimers.BloodRushSplitsConfig", List.of("enabled"));
        off.put("instaclearwarning.InstaClearWarningConfig", List.of("enabled"));
        off.put(ESP, List.of("starredMobs", "hideGhostMobs", "felSkulls", "bats"));
        off.put(ALERTS, List.of("rareRoomAlert", "roomAlertsEnabled", "secretSoundEnabled", "secretClickedEnabled"));
        off.put("dungeoninfo.DungeonInfoConfig", List.of("secretsHudEnabled"));
        off.put("dungeonqol.DungeonQolConfig", List.of("roomHud"));
        off.put("creationcooldown.CreationCooldownConfig", List.of("enabled"));
        off.put("runstats.RunStatsConfig", List.of("enabled"));
        off.put("runsummary.RunSummaryConfig", List.of("enabled"));
        off.put("carrytracker.CarryTrackerConfig", List.of("enabled"));
        off.put("etherwarp.EtherwarpWaypointsConfig", List.of("highlightBlocks"));
        off.put("spiritleap.SpiritLeapOverlayConfig", List.of("enabled"));
        off.put("secrets.SecretsConfig", List.of("ignoreUseless"));
        if (Mod.has("mapcycler.MapCyclerConfig")) {
            off.put("mapcycler.MapCyclerConfig", List.of("showHud"));
        }
        off.forEach((cfg, fields) -> fields.forEach(f -> s.field(cfg, f, false)));
        return s;
    }

    private static Runnable set(String cfg, String field, Object value) {
        Object target = Mod.cfg(cfg);
        Object old = Mod.field(target, field);
        setInstanceField(target, field, value);
        return () -> setInstanceField(target, field, old);
    }

    private static Runnable both(Runnable a, Runnable b) {
        return () -> Arrays.asList(a, b).forEach(Runnable::run);
    }

    @SuppressWarnings("unchecked")
    private static List<Object> consumers() {
        return (List<Object>) Mod.field(MAP, "CONSUMERS");
    }

    private static BooleanSupplier consumer(String name) {
        for (Object rec : consumers()) {
            if (name.equals(Mod.field(rec, "name"))) {
                return (BooleanSupplier) Mod.field(rec, "on");
            }
        }
        return null;
    }

    private static Object entryOf(int idx) {
        return ((Object[]) Mod.field(MAP, "roomEntryGrid"))[idx];
    }
}
