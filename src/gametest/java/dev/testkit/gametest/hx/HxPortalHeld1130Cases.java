package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Mod branch portaltint3-1130 (killer560 11-30 10:51 PM: the Watcher's portal plain purple at score 262 on F7, his
 * jar with both earlier portal fixes). His party went straight from the last run's boss into the next run: the held run
 * was dropped, and Score Calculator's tick (registered before LiveMap's) started the new run while LiveMap still held
 * the old run's boss latch, so it latched "in the boss" for the whole new run and Color Portal never drew.
 * 1130-preboss-portal-held repeats that: LiveMap latched in the boss, the held run dropped in the same tick, then the
 * Watcher's line with the player in the room and his portal placed 3 s later. Every portal block must be tinted and
 * drawn, and Score Calculator must not count the new run as in the boss.
 */
final class HxPortalHeld1130Cases {

    private static final int AT_X = -24, AT_Y = 130, AT_Z = -24;
    private static final String CALC = "scorecalc.ScoreCalculatorFeature";

    private HxPortalHeld1130Cases() {
    }

    static void register(Session s) {
        s.test("1130-preboss-portal-held", HxPortalHeld1130Cases::body);
    }

    private static void body(Session c) throws Exception {
        Vec3 home = c.onClient(mc -> mc.player.position());
        String area = (AT_X - 16) + " " + (AT_Z - 16) + " " + (AT_X + 16) + " " + (AT_Z + 16);
        c.server().command("forceload add " + area);
        c.server().command("fill " + (AT_X - 8) + " " + (AT_Y - 1) + " " + (AT_Z - 8) + " " + (AT_X + 8) + " " + (AT_Y - 1) + " " + (AT_Z + 8) + " minecraft:stone");
        c.server().command("fill " + (AT_X - 8) + " " + AT_Y + " " + (AT_Z - 8) + " " + (AT_X + 8) + " " + (AT_Y + 8) + " " + (AT_Z + 8) + " minecraft:air");
        c.server().command("tp @a " + (AT_X + 0.5) + " " + AT_Y + " " + (AT_Z + 0.5) + " 0 0");
        try {
            c.waitUntil("standing at the spot", mc -> mc.player.blockPosition().equals(new BlockPos(AT_X, AT_Y, AT_Z)), 100);
            try (Settings set = new Settings(c).with(HxDocDhud1101Cases.SCORE_CFG, "Enabled", false)
                    .with(HxDocDhud1101Cases.SCORE_CFG, "CryptReminder", false)
                    .with(HxDocDhud1101Cases.SCORE_CFG, "PreBossWarning", true)
                    .with(HxDocDhud1101Cases.SCORE_CFG, "PreBossMageOnly", false)
                    .with(HxDocDhud1101Cases.SCORE_CFG, "PreBossPermanent", false)
                    .with(HxDocDhud1101Cases.SCORE_CFG, "PreBossPortalColor", true)
                    .with(HxDocDhud1101Cases.SCORE_CFG, "ScoreWarningSound", false)) {
                dungeon(c, "crypts", 2, "secrets", 10, "secretsPercent", "30.0", "rooms", 20);
                sidebar(c, "template", "dungeon", "floor", "F7", "time", "05m 00s", "cleared", 80);
                c.ctx().waitTicks(20);
                // The last run's boss, then its held run dropped for this one, both before the next client tick.
                int gen0 = c.onClient(mc -> ((Number) Mod.field("secrets.DungeonRun", "generation")).intValue());
                run(c, () -> {
                    Mod.setField("livemap.LiveMapFeature", "bossLatched", true);
                    Mod.setField("secrets.DungeonRun", "generation", gen0 + 1);
                });
                c.waitUntil("LiveMap dropped the old boss latch",
                        mc -> !(Boolean) Mod.field("livemap.LiveMapFeature", "bossLatched"), 40);
                int ticks = c.onClient(mc -> ((Number) Mod.field(CALC, "runTicks")).intValue());
                if (ticks > 60) {
                    throw new AssertionError("Score Calculator did not start a new run on the dropped held run (runTicks " + ticks + ")");
                }
                c.ctx().waitTicks(60);
                c.hx().chat(HxDocDhud1101Cases.WATCHER_LINE);
                c.ctx().waitTicks(60);
                List<BlockPos> real = HxPortalLate1130Cases.portal(c, AT_X - 1, AT_Y, AT_Z + 4);
                c.waitUntil("Watcher's portal tinted", mc -> {
                    if (((Number) Mod.staticCall(HxDocDhud1101Cases.WARN, "portalColor")).intValue() == 0) {
                        return false;
                    }
                    List<?> got = (List<?>) Mod.field(HxDocDhud1101Cases.WARN, "portalBlocks");
                    return got.containsAll(real);
                }, 160);
                int frames0 = c.onClient(mc -> ((Number) Mod.staticCall(HxDocDhud1101Cases.WARN, "portalFrames")).intValue());
                c.ctx().waitTicks(10);
                int frames1 = c.onClient(mc -> ((Number) Mod.staticCall(HxDocDhud1101Cases.WARN, "portalFrames")).intValue());
                boolean inBoss = c.onClient(mc -> (Boolean) Mod.field(CALC, "inBoss"));
                System.out.println("PORTALHELD blocks=" + real.size() + " frames=" + (frames1 - frames0) + " inBoss=" + inBoss);
                if (inBoss) {
                    throw new AssertionError("Score Calculator counts the new run as in the boss");
                }
                if (frames1 <= frames0) {
                    throw new AssertionError("tint found but not drawn (portalFrames " + frames0 + " -> " + frames1 + ")");
                }
            }
        } finally {
            HxPortalLate1130Cases.clear(c, AT_X - 1, AT_Y, AT_Z + 4);
            c.server().command("tp @a " + home.x + " " + home.y + " " + home.z);
            c.server().command("forceload remove " + area);
            run(c, () -> {
                Mod.setField("livemap.LiveMapFeature", "bossLatched", false);
                Mod.setField(CALC, "inBoss", false);
            });
        }
    }
}
