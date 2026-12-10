package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;

import static dev.testkit.gametest.hx.HxKit.*;

/** Mod branch economyfix-1210: the Blood Rush Splits HUD draws in game once Mort's line starts a rush, and not before. */
final class HxBloodRushHud1210Cases {

    private static final String RUSH = "splittimers.BloodRushSplits";
    private static final String SEEN = "hud.HudSeen";
    private static final String ID = "blood_rush_splits";

    private HxBloodRushHud1210Cases() {
    }

    static void register(Session s) {
        s.test("1210-hx-bloodrush-hud", HxBloodRushHud1210Cases::hud);
    }

    private static boolean drawn(Session c) {
        return (Boolean) c.onClient(mc -> Mod.staticCall(SEEN, "drawnRecently", ID));
    }

    private static void hud(Session c) {
        try (Settings set = new Settings(c).with("splittimers.SplitTimersConfig", "Enabled", true)
                .with("splittimers.BloodRushSplitsConfig", "Enabled", true)) {
            dungeon(c);
            run(c, () -> {
                Mod.staticCall(RUSH, "resetForTest");
                Mod.staticCall(SEEN, "forget", ID);
            });
            c.ctx().waitTicks(10);
            c.check(!drawn(c), "the HUD drew before any rush started");
            run(c, () -> Mod.staticCall(RUSH, "lineForTest",
                    "[NPC] Mort: Here, I found this map when I first entered the dungeon.", System.currentTimeMillis(), 0L));
            c.waitUntil("the Blood Rush Splits HUD drawn in game", mc -> (Boolean) Mod.staticCall(SEEN, "drawnRecently", ID), 60);
            c.note("drawn after Mort's line");
        } finally {
            run(c, () -> Mod.staticCall(RUSH, "resetForTest"));
        }
    }
}
