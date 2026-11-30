package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Mod branch portalhl-1129 (killer560 11-29: on some runs the Score Warning portal had no tint). The old scan looked only
 * 24 blocks around the player, so a portal farther away got none. 1129-preboss-portal-far builds a portal 50 blocks from
 * the player, fires the Watcher's line and requires the tint on it (color set, blocks counted).
 */
final class HxPortalFar1129Cases {

    private static final int AT_X = -300, AT_Y = 120, AT_Z = -300, FAR = 50;

    private HxPortalFar1129Cases() {
    }

    static void register(Session s) {
        s.test("1129-preboss-portal-far", HxPortalFar1129Cases::body);
    }

    private static void body(Session c) throws Exception {
        Vec3 home = c.onClient(mc -> mc.player.position());
        c.server().command("forceload add " + (AT_X - 16) + " " + (AT_Z - 16) + " " + (AT_X + FAR + 16) + " " + (AT_Z + 16));
        c.server().command("fill " + (AT_X - 8) + " " + (AT_Y - 1) + " " + (AT_Z - 8) + " " + (AT_X + FAR + 8) + " " + (AT_Y - 1) + " " + (AT_Z + 8) + " minecraft:stone");
        c.server().command("fill " + (AT_X - 8) + " " + AT_Y + " " + (AT_Z - 8) + " " + (AT_X + FAR + 8) + " " + (AT_Y + 8) + " " + (AT_Z + 8) + " minecraft:air");
        c.server().command("tp @a " + (AT_X + 0.5) + " " + AT_Y + " " + (AT_Z + 0.5) + " 0 0");
        c.waitUntil("standing at the spot", mc -> mc.player.blockPosition().equals(new BlockPos(AT_X, AT_Y, AT_Z)), 100);
        int px = AT_X + FAR;
        c.server().command("fill " + px + " " + AT_Y + " " + AT_Z + " " + (px + 3) + " " + (AT_Y + 4) + " " + AT_Z + " minecraft:obsidian");
        c.server().command("fill " + (px + 1) + " " + (AT_Y + 1) + " " + AT_Z + " " + (px + 2) + " " + (AT_Y + 3) + " " + AT_Z + " minecraft:nether_portal[axis=x]");
        c.ctx().waitTicks(20);
        try (Settings set = new Settings(c).with(HxDocDhud1101Cases.SCORE_CFG, "Enabled", false)
                .with(HxDocDhud1101Cases.SCORE_CFG, "CryptReminder", false)
                .with(HxDocDhud1101Cases.SCORE_CFG, "PreBossWarning", true)
                .with(HxDocDhud1101Cases.SCORE_CFG, "PreBossMageOnly", false)
                .with(HxDocDhud1101Cases.SCORE_CFG, "PreBossPermanent", false)
                .with(HxDocDhud1101Cases.SCORE_CFG, "PreBossPortalColor", true)
                .with(HxDocDhud1101Cases.SCORE_CFG, "ScoreWarningSound", false)) {
            dungeon(c, "crypts", 2, "secrets", 10, "secretsPercent", "30.0", "rooms", 20);
            sidebar(c, "template", "dungeon", "floor", "F7", "time", "05m 00s", "cleared", 80);
            run(c, () -> {
                Mod.staticCall(HxDocDhud1101Cases.WARN, "reset");
                Mod.setField("livemap.LiveMapFeature", "bossLatched", false);
                Mod.setField("secrets.DungeonState", "bossPhaseActive", false);
                Mod.setField("scorecalc.ScoreCalculatorFeature", "inBoss", false);
                Mod.setField("scorecalc.ScoreCalculatorFeature", "bloodDone", false);
                Mod.setField("scorecalc.ScoreCalculatorFeature", "expectingBloodUpdate", false);
            });
            c.hx().chat(HxDocDhud1101Cases.WATCHER_LINE);
            c.waitUntil("far portal tinted", mc -> ((Number) Mod.staticCall(HxDocDhud1101Cases.WARN, "portalBlockCount")).intValue() > 0
                    && ((Number) Mod.staticCall(HxDocDhud1101Cases.WARN, "portalColor")).intValue() != 0, 120);
            int n = ((Number) c.onClient(mc -> Mod.staticCall(HxDocDhud1101Cases.WARN, "portalBlockCount"))).intValue();
            System.out.println("PORTALFAR blocks=" + n);
            if (n != 6) {
                throw new AssertionError("expected 6 portal blocks, got " + n);
            }
        } finally {
            c.server().command("tp @a " + home.x + " " + home.y + " " + home.z);
            c.server().command("forceload remove " + (AT_X - 16) + " " + (AT_Z - 16) + " " + (AT_X + FAR + 16) + " " + (AT_Z + 16));
            run(c, () -> Mod.setField("livemap.LiveMapFeature", "bossLatched", false));
        }
    }
}
