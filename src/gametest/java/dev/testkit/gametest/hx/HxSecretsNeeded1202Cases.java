package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;

import java.lang.reflect.Array;
import java.util.List;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Mod branch secretsneeded-early-1202 (killer560, 2026-12-02, his screenshot at 0 secrets found with every room named: "Why
 * does the map not show how many actual secrets I need?"; the footer read "Secrets: 0/?"). The tab list gives the floor's
 * secret total only once a secret is found, so the Score Calculator now takes the sum of the room database's secret counts
 * while every room of the map is identified and revealed and every door leads to a room on the map.
 * <ul>
 *   <li>1202-hx-secretsneeded-early: three rooms and two doors built into the live map, 0 secrets in the tab list: the
 *       calculator's total is the three rooms' sum and S+ needs a positive number of secrets (a floor that never needs
 *       one reads "?"); the score itself is the same as with the map unknown; a door to a room not on the map, or one room
 *       the map has not identified, brings "?" back (total 0, needed -1); and a total from the tab list wins over the sum.</li>
 * </ul>
 */
final class HxSecretsNeeded1202Cases {

    private static final String MAP = "livemap.LiveMapFeature";
    private static final String MAP_CFG = "livemap.LiveMapConfig";
    private static final String DB = "roomdatabase.RoomDatabase";
    private static final String[] ROOMS = {"Old Trap", "Water Board", "Quiz"};

    private HxSecretsNeeded1202Cases() {
    }

    static void register(Session s) {
        s.test("1202-hx-secretsneeded-early", HxSecretsNeeded1202Cases::early);
    }

    private static void cell(String field, int idx, Object value) {
        Array.set(Mod.field(MAP, field), idx, value);
    }

    private static Object tile(String name) {
        @SuppressWarnings({"unchecked", "rawtypes"})
        Object t = Enum.valueOf((Class) Mod.cls(MAP + "$Tile"), name);
        return t;
    }

    private static Object result(Session c) {
        return c.onClient(mc -> Mod.staticCall("scorecalc.ScoreCalculatorFeature", "currentResult"));
    }

    private static int num(Session c, String accessor) {
        return c.onClient(mc -> {
            Object r = Mod.staticCall("scorecalc.ScoreCalculatorFeature", "currentResult");
            return r == null ? -99 : ((Number) Mod.call(r, accessor)).intValue();
        });
    }

    private static void remap(Session c) {
        run(c, () -> Mod.setField(MAP, "groupsDirty", true));
        c.ctx().waitTicks(14); // the calculator reads every 10 ticks
    }

    private static void early(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the case draws the map without a map item (Funny Map, cheat-only)");
            return;
        }
        int expect = 0;
        try (Settings set = new Settings(c).with(MAP_CFG, "FunnyMap", true).with("scorecalc.ScoreCalculatorConfig", "Enabled", true)) {
            dungeon(c, "secrets", 0, "secretsPercent", "0.0", "crypts", 0, "rooms", 0, "deaths", 0);
            c.check(dev.testkit.gametest.Scenario.ensureRoomDatabase(c.ctx()) > 0, "no saved room database to copy in");
            run(c, () -> Mod.setField(MAP, "lastScanAtMs", Long.MAX_VALUE)); // the world scan must not rewrite the cells
            for (String n : ROOMS) {
                Object e = c.onClient(mc -> Mod.staticCall(DB, "lookupByName", n));
                c.check(e != null, "the room database has no " + n);
                expect += ((Number) c.onClient(mc -> Mod.field(e, "secrets"))).intValue();
            }
            int want = expect;
            run(c, () -> {
                // The world scan has already read the hub's own floor as rooms; the test's floor is these cells only.
                for (int i = 0; i < Array.getLength(Mod.field(MAP, "grid")); i++) {
                    cell("grid", i, tile("UNKNOWN"));
                    cell("roomEntryGrid", i, null);
                }
                for (int i = 0; i < ROOMS.length; i++) {
                    cell("grid", i * 2, tile("ROOM"));
                    cell("roomEntryGrid", i * 2, Mod.staticCall(DB, "lookupByName", ROOMS[i]));
                }
                cell("grid", 1, tile("DOOR_NORMAL"));
                cell("grid", 3, tile("DOOR_NORMAL"));
            });
            remap(c);
            int total = num(c, "totalSecrets");
            int needed = num(c, "secretsNeeded");
            c.check(total == want, "known floor: total " + total + ", want the rooms' sum " + want);
            c.check(needed > 0 && needed <= total, "known floor: secretsNeeded " + needed + " for total " + total);
            int score = num(c, "total");

            // A door leading to a room that is not on the map yet: the floor is not fully known.
            run(c, () -> cell("grid", 5, tile("DOOR_NORMAL")));
            remap(c);
            c.check(num(c, "totalSecrets") == 0 && num(c, "secretsNeeded") == -1,
                    "door to an unseen room: total " + num(c, "totalSecrets") + ", needed " + num(c, "secretsNeeded"));
            c.check(num(c, "total") == score, "the score moved with the secret total: " + score + " -> " + num(c, "total"));
            run(c, () -> cell("grid", 5, tile("UNKNOWN")));

            // One room the map has not identified.
            run(c, () -> Mod.setField("livemap.RoomStatus", "hiddenForTest", "Quiz"));
            remap(c);
            c.check(num(c, "totalSecrets") == 0, "an unidentified room: total " + num(c, "totalSecrets"));
            run(c, () -> Mod.setField("livemap.RoomStatus", "hiddenForTest", null));
            remap(c);
            c.check(num(c, "totalSecrets") == want, "known again: total " + num(c, "totalSecrets") + ", want " + want);

            // Hypixel's own total, once a secret is found, wins: 10 found at 20 percent is 50.
            dungeon(c, "secrets", 10, "secretsPercent", "20.0", "crypts", 0, "rooms", 5, "deaths", 0);
            c.waitUntil("the tab total 50", mc -> num(c, "totalSecrets") == 50, 60);
            c.note("sum " + want + " (" + String.join(", ", ROOMS) + ") needed " + needed + ", score " + score + "; tab total 50 wins");
        } finally {
            run(c, () -> {
                for (int i = 0; i < 6; i++) {
                    cell("grid", i, tile("UNKNOWN"));
                    cell("roomEntryGrid", i, null);
                }
                Mod.setField("livemap.RoomStatus", "hiddenForTest", null);
                Mod.setField(MAP, "groupsDirty", true);
            });
            hub(c);
        }
    }
}
