package dev.testkit.gametest.hx;

import dev.testkit.gametest.GhostMobKit;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Latency;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;

import java.util.List;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * A slow line ({@value #SLOW_MS} ms round trip), for waits that were a fixed number of ticks (mod slowline-others-1231).
 * <ul>
 *   <li>1231-hx-ghostmob-slow-line: casts answered {@value #ANSWER_TICKS} ticks after the use still count as blasts that
 *   hit nobody, so the dead body goes.</li>
 *   <li>1231-hx-secretwait-slow-line: a chest and an essence that are still air are waited for past the fast line's ticks,
 *   and not a tick longer than before on the fast line.</li>
 * </ul>
 */
final class HxSlowLine1231Cases {

    private static final int SLOW_MS = 600;
    private static final int ANSWER_TICKS = SLOW_MS / 50 + 2;
    /** By then several pings have been answered on the slow line. */
    private static final int KNOWN_TICKS = 100;
    private static final String SPOTS = "autosecret.SecretSpots";
    private static final String CHEAT = "cheatutils.CheatUtilsConfig";

    private HxSlowLine1231Cases() {
    }

    static void register(Session s) {
        s.test("1231-hx-ghostmob-slow-line", HxSlowLine1231Cases::ghost);
        s.test("1231-hx-secretwait-slow-line", HxSlowLine1231Cases::secretWait);
    }

    private static void line(Session c, int ms) {
        c.onClient(mc -> {
            if (ms > 0) {
                Latency.install(ms);
            } else {
                Latency.remove();
            }
            return null;
        });
    }

    private static void slowCast(Session c, int hits) {
        run(c, () -> {
            var mc = Minecraft.getInstance();
            mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
        });
        c.ctx().waitTicks(ANSWER_TICKS);
        run(c, () -> GhostMobKit.impact(Minecraft.getInstance(), hits));
        c.ctx().waitTicks(2);
    }

    private static void ghost(Session c) {
        try (Settings set = new Settings(c).with(HxGhostMob1109Cases.CFG, "HideGhostMobs", true)) {
            Vec3 me = HxGhostMob1109Cases.start(c);
            HxGhostMob1109Cases.spawn(c, "wither_skeleton", HxGhostMob1109Cases.WITHER, me.add(2, 0, 1),
                    "✯ Healing Withermancer 1.3M❤");
            line(c, SLOW_MS);
            c.ctx().waitTicks(KNOWN_TICKS);
            slowCast(c, 1);
            HxGhostMob1109Cases.expect(c, "live", HxGhostMob1109Cases.WITHER, HxGhostMob1109Cases.WITHER + 3,
                    "a still mob after a cast that hit somebody");
            slowCast(c, 0);
            slowCast(c, 0);
            HxGhostMob1109Cases.expect(c, "gone", HxGhostMob1109Cases.WITHER, HxGhostMob1109Cases.WITHER + 3,
                    "a mob in reach of two casts that hit nobody, answered " + ANSWER_TICKS + " ticks after each use");
        } finally {
            line(c, 0);
            HxGhostMob1109Cases.cleanup(c, null, HxGhostMob1109Cases.BODIES);
        }
    }

    private static boolean waits(Session c, String method, long waited) {
        return c.onClient(mc -> Mod.staticCall(SPOTS, method, mc, waited) != null);
    }

    private static void secretWait(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Secret Aura is cheat-only");
            return;
        }
        try (Settings set = new Settings(c).with(CHEAT, "SecretAuraEnabled", true).with(CHEAT, "AuraChests", true)
                .with(CHEAT, "AuraEssence", true).with("autoroutes.AutoRoutesConfig", "Enabled", true)) {
            dungeon(c);
            c.waitUntil("he stands", mc -> mc.player.onGround(), 100);
            BlockPos at = c.onClient(mc -> mc.player.blockPosition().offset(2, 1, 0));
            c.onClient(mc -> {
                Mod.setField(SPOTS, "chestSpotsForTest", List.of(at));
                Mod.setField(SPOTS, "essenceSpotsForTest", List.of(at));
                return null;
            });
            c.ctx().waitTicks(KNOWN_TICKS);
            c.check(waits(c, "chestNotThereYet", 14) && waits(c, "essenceNotThereYet", 7),
                    "fast line: nothing is waited for (nothing tested)");
            c.check(!waits(c, "chestNotThereYet", 15) && !waits(c, "essenceNotThereYet", 8),
                    "fast line: waited longer than before");
            line(c, SLOW_MS);
            c.ctx().waitTicks(KNOWN_TICKS);
            c.check(waits(c, "chestNotThereYet", 16), "slow line: a chest is given up on before its block can be here");
            c.check(waits(c, "essenceNotThereYet", 14), "slow line: an essence is given up on before its skull can be here");
            c.check(!waits(c, "chestNotThereYet", 60) && !waits(c, "essenceNotThereYet", 60), "slow line: waits for ever");
        } finally {
            line(c, 0);
            c.onClient(mc -> {
                Mod.setField(SPOTS, "chestSpotsForTest", null);
                Mod.setField(SPOTS, "essenceSpotsForTest", null);
                return null;
            });
        }
    }
}
