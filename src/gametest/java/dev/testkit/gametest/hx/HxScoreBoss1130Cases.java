package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Mod branch scorecalc-boss-1130 (killer560 11-30: "every one of the scores my map shows is always wrong once i enter the
 * boss ... always low"). In the boss Hypixel's sidebar reads "Cleared: 100% (304)", its exact live score (301 there = the
 * end screen's 301, logger 22:52-22:54), while the estimate missed bonus kills nobody on this client saw (300).
 * 1130-hx-scorecalc-boss: the pre-boss estimate comes first (components read from the tab list), then the boss is entered
 * with the same tab list (Dungeon Stats stay in the boss) and a 100% sidebar carrying (304): the shown score is 304 and the
 * tab components are unchanged (the run was not reset), then 301 shows 301, and a sidebar without a score changes nothing.
 */
final class HxScoreBoss1130Cases {

    private static final String SCF = "scorecalc.ScoreCalculatorFeature";
    private static final String CFG = "scorecalc.ScoreCalculatorConfig";

    private HxScoreBoss1130Cases() {
    }

    static void register(Session s) {
        s.test("1130-hx-scorecalc-boss", HxScoreBoss1130Cases::body);
    }

    private static void boss(Session c, String cleared) {
        c.hx().sidebar("§e§lSKYBLOCK", "§711/30/26 §8m11HX", "", " §7⏣ §cThe Catac§combs §7(F7)", "", "Time Elapsed: §a01m 53s",
                cleared, "", "§ewww.hypixel.net");
    }

    private static int total(Session c) {
        Object r = c.onClient(mc -> Mod.staticCall(SCF, "currentResult"));
        return r == null ? -1 : ((Number) Mod.call(r, "total")).intValue();
    }

    private static String parts(Session c) {
        return c.onClient(mc -> {
            Object in = Mod.staticCall(SCF, "currentInputs");
            return in == null ? "none" : Mod.call(in, "secretsPercent") + "/" + Mod.call(in, "crypts") + "/"
                    + Mod.call(in, "completedRooms") + "/" + Mod.call(in, "secretsFound");
        });
    }

    private static void body(Session c) throws Exception {
        try (Settings set = new Settings(c).with(CFG, "Enabled", true)) {
            dungeon(c, "crypts", 7, "secrets", 42, "secretsPercent", "87.5", "rooms", 36);
            // An earlier case's bat or prince would carry over and can make the estimate equal Hypixel's 301.
            run(c, HxBatCases::newRunNow);
            boss(c, "Cleared: §a97% §8(271)");
            // The new run starts on the next tick and clears the calculator: only this sidebar's 97% shows that is behind us.
            c.waitUntil("pre-boss estimate", mc -> ((Number) Mod.staticField(SCF, "clearedPercent")).intValue() == 97
                    && total(c) > 0 && parts(c).startsWith("87.5/7/36/42"), 120);
            String before = parts(c);
            int estimate = total(c);
            run(c, () -> {
                Mod.setField(SCF, "inBoss", true);
                Mod.setField(SCF, "bloodDone", true);
            });
            boss(c, "Cleared: §a100% §8(304)");
            c.waitUntil("Hypixel's boss score shown", mc -> total(c) == 304, 120);
            c.check(parts(c).equals(before), "boss entry changed the tab components: " + before + " -> " + parts(c));
            boss(c, "Cleared: §a100% §8(301)");
            c.waitUntil("boss score follows Hypixel to 301", mc -> total(c) == 301, 120);
            boss(c, "Cleared: §a100%");
            c.waitUntil("no sidebar score: the estimate again", mc -> total(c) > 0 && total(c) != 301, 120);
            System.out.println("SCOREBOSS estimate=" + estimate + " parts=" + before);
        }
    }
}
