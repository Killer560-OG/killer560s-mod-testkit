package dev.testkit.gametest.logic;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.mod.Mod;

/**
 * Mod branch bughunt-ps-1216: the dungeon map wrote its "Map layout" / "Map cells" pair on every map version bump, even
 * when neither line changed (his 12-12..12-15 logs: 1,084 back-to-back identical "Map cells" lines, four pairs in one
 * second). 1216-logic-map-log-dedupe: a bump with the same rooms logs nothing; a real change still logs one pair.
 */
final class MapLogDedupe1216Cases {

    private MapLogDedupe1216Cases() {
    }

    private static long pairs(int version) {
        Mod.setField("livemap.LiveMapFeature", "mapVersion", version);
        long mark = LogTap.mark();
        Mod.staticCall("livemap.LiveMapHudElement", "logLayout");
        return LogTap.since(mark).stream().filter(l -> l.contains("Map layout: ")).count();
    }

    static void dedupe(LogicCase c) {
        Object before = Mod.field("livemap.LiveMapFeature", "mapVersion");
        try {
            pairs(1_000_001);
            long again = pairs(1_000_002);
            long third = pairs(1_000_003);
            c.check("a version bump with the same layout logs no second pair", again == 0 && third == 0,
                    again + " and " + third + " 'Map layout' line(s) after unchanged bumps, want 0");
            Mod.setField("livemap.LiveMapHudElement", "loggedLayout", "Map layout: changed");
            long changed = pairs(1_000_004);
            c.check("a changed layout still logs once", changed == 1, changed + " 'Map layout' line(s), want 1");
        } catch (RuntimeException | AssertionError e) {
            c.check("hook ran: " + e, false);
        } finally {
            Mod.setField("livemap.LiveMapFeature", "mapVersion", before);
        }
    }
}
