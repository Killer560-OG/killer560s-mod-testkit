package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.world.phys.Vec3;

/**
 * Mod branch burn1212-chestwp: a chest Hypixel answers with "That chest is locked!" (a puzzle reward before the solve)
 * was never clicked again by Secret Aura (given up after two tries) or Secret Triggerbot (one click per block). The chest
 * here is a vanilla one kept shut by stone on top, so the server opens nothing; the line is Hypixel's own.
 */
final class HxChestLockedCases {

    private static final String LINE = "§cThat chest is locked!";
    private static final String CU = "cheatutils.CheatUtilsConfig";
    private static final int X = -417;
    private static final int Y = 151;
    private static final int Z = -421;

    private HxChestLockedCases() {
    }

    static void register(Session s) {
        s.test("1212-chestlocked-aura", HxChestLockedCases::aura);
        s.test("1212-chestlocked-trigger", HxChestLockedCases::trigger);
    }

    private static void chest(Session c) {
        c.hx().call("dungeon.tp", "x", -419.5, "y", 151.0, "z", -419.5, "yaw", 0f, "pitch", -90f);
        c.server().command("setblock " + X + " " + (Y + 1) + " " + Z + " stone");
        c.server().command("setblock " + X + " " + Y + " " + Z + " chest");
        c.waitUntil("the client to have the chest", mc -> mc.level.getBlockState(new net.minecraft.core.BlockPos(X, Y, Z))
                .is(net.minecraft.world.level.block.Blocks.CHEST), 100);
    }

    private static void clear(Session c) {
        c.server().command("fill " + X + " " + Y + " " + Z + " " + X + " " + (Y + 1) + " " + Z + " air");
        c.hx().call("dungeon.tp", "x", -419.5, "y", 151.0, "z", -419.5, "yaw", 0f, "pitch", 0f);
    }

    private static int clicks(Session c, long since) {
        return (int) c.hx().events(since, "use_block").stream()
                .filter(e -> e.getAsJsonArray("pos").get(0).getAsInt() == X
                        && e.getAsJsonArray("pos").get(2).getAsInt() == Z).count();
    }

    private static void awaitClicks(Session c, long since, int want, String what) {
        for (int i = 0; i < 100 && clicks(c, since) < want; i++) {
            c.ctx().waitTicks(1);
        }
        c.check(clicks(c, since) >= want, what + ": " + clicks(c, since) + " click(s), wanted " + want);
    }

    private static void aura(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Secret Aura is cheat-only");
            return;
        }
        c.server().command("fill -423 150 -405 -416 150 -399 stone");
        try (HxKit.Settings d = HxTriggerDelayCases.dungeon(c)) {
            chest(c);
            long since = c.hx().head();
            try (HxKit.Settings on = new HxKit.Settings(c).with(CU, "AuraChests", true)
                    .with(CU, "SecretAuraEnabled", true).with(CU, "AuraCooldownMs", 0)) {
                for (int n = 1; n <= 2; n++) {
                    awaitClicks(c, since, n, "the aura on the locked chest");
                    c.hx().chat(LINE);
                }
                c.ctx().waitTicks(60);
                int near = clicks(c, since);
                c.check(near == 2, "standing by the locked chest the aura should stop at 2 clicks, sent " + near);
                c.hx().call("dungeon.tp", "x", -419.5, "y", 151.0, "z", -401.5, "yaw", 0f, "pitch", 0f);
                c.ctx().waitTicks(20);
                c.hx().call("dungeon.tp", "x", -419.5, "y", 151.0, "z", -419.5, "yaw", 0f, "pitch", 0f);
                awaitClicks(c, since, 3, "the aura after walking away and back");
                c.note("locked chest: 2 clicks, none more while by it, clicked again after coming back");
            }
        } finally {
            clear(c);
            c.server().command("fill -423 150 -405 -416 150 -399 air");
        }
    }

    private static void trigger(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Secret Triggerbot is cheat-only");
            return;
        }
        String cfg = "secrettrigger.SecretTriggerbotConfig";
        Vec3 aim = new Vec3(X + 0.5, Y + 0.4, Z + 0.5);
        try (HxKit.Settings d = HxTriggerDelayCases.dungeon(c);
             HxKit.Settings on = new HxKit.Settings(c).with(cfg, "Enabled", true).with(cfg, "SwapEnabled", false)
                     .with(cfg, "DelayMs", 0)) {
            chest(c);
            TriggerTiming.lookAway(c);
            c.ctx().waitTicks(10);
            long since = c.hx().head();
            TriggerTiming.look(c, aim);
            awaitClicks(c, since, 1, "the first look");
            c.hx().chat(LINE);
            c.ctx().waitTicks(30);
            int held = clicks(c, since);
            c.check(held == 1, "still looking at the locked chest it should not click again, sent " + held);
            TriggerTiming.lookAway(c);
            c.ctx().waitTicks(10);
            TriggerTiming.look(c, aim);
            awaitClicks(c, since, 2, "looking back after the locked line");
            c.note("locked chest: one click a look, clicked again on the next look");
        } finally {
            clear(c);
        }
    }
}
