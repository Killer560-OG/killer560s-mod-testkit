package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Ability Cooldowns and the Gyrokinetic Wand (item-timers-1223). Gravity Storm is a left click, its sound an enderman
 * teleport at pitch 0.619: that sound starts the 30 s timer right behind his left click with the wand in hand, and never
 * behind any other click, since every storm of a teammate makes the same sound.
 */
final class HxItemTimers1223Cases {

    private static final String CFG = "abilitycooldown.AbilityCooldownConfig";
    private static final String ST = "abilitycooldown.AbilityCooldownState";

    private HxItemTimers1223Cases() {
    }

    static void register(Session s) {
        s.test("1223-gyro-left-click", HxItemTimers1223Cases::leftClick);
        s.test("1223-gyro-others-storm", HxItemTimers1223Cases::othersStorm);
    }

    private static Settings settings(Session c) {
        return new Settings(c).with(CFG, "Enabled", true).with(CFG, "SoundDetection", true).with(CFG, "DungeonOnly", false)
                .with(CFG, "ClickWindowMs", 1000);
    }

    private static void hold(Session c, String id) {
        c.hx().give(0, "minecraft:blaze_rod[custom_data={id:\"" + id + "\"}]");
        c.onClient(mc -> {
            Mod.staticCall(ST, "reset");
            mc.player.getInventory().setSelectedSlot(0);
            return null;
        });
        c.waitUntil(id + " in hand", mc -> id.equals(Mod.staticCall(ST, "heldId")), 40);
        c.ctx().waitTicks(4);
    }

    private static void storm(Session c) {
        c.hx().sound("minecraft:entity.enderman.teleport", 1.0, 0.61904764);
    }

    private static long left(Session c, String ability) {
        return c.onClient(mc -> ((Number) Mod.staticCall(ST, "remainingMs", Mod.enumValue("abilitycooldown.ItemAbility", ability))).longValue());
    }

    private static void leftClick(Session c) {
        try (Settings set = settings(c)) {
            hold(c, "GYROKINETIC_WAND");
            c.ctx().getInput().pressKey(o -> o.keyAttack);
            storm(c);
            Object ability = c.onClient(mc -> Mod.enumValue("abilitycooldown.ItemAbility", "GYROKINETIC_WAND_LEFT"));
            c.waitUntil("the Gravity Storm timer after his left click", mc -> (Boolean) Mod.staticCall(ST, "isOnCooldown", ability), 40);
            long ms = left(c, "GYROKINETIC_WAND_LEFT");
            c.note("Gravity Storm: " + ms + " ms left");
            c.check(ms <= 30_000 && ms > 27_000, "the Gravity Storm timer reads " + ms + " ms, want about 30 s");
        } finally {
            c.hx().give(0, "minecraft:air");
        }
    }

    private static void othersStorm(Session c) {
        try (Settings set = settings(c)) {
            // Shadow Fury shares the sound: its own timer proves that both the click and the sound arrived.
            hold(c, "SHADOW_FURY");
            c.ctx().getInput().pressKey(o -> o.keyAttack);
            c.ctx().getInput().pressKey(o -> o.keyUse);
            storm(c);
            Object fury = c.onClient(mc -> Mod.enumValue("abilitycooldown.ItemAbility", "SHADOW_FURY"));
            c.waitUntil("the Shadow Fury timer", mc -> (Boolean) Mod.staticCall(ST, "isOnCooldown", fury), 40);
            c.check(left(c, "GYROKINETIC_WAND_LEFT") == 0, "a teammate's Gravity Storm started his timer while he clicked with another item");
            // The wand's right click is Cells Alignment, not the storm; his left click afterwards proves the sound arrives.
            hold(c, "GYROKINETIC_WAND");
            c.ctx().getInput().pressKey(o -> o.keyUse);
            storm(c);
            c.ctx().waitTicks(10);
            c.check(left(c, "GYROKINETIC_WAND_LEFT") == 0, "a teammate's Gravity Storm started his timer after his right click with the wand");
            c.ctx().getInput().pressKey(o -> o.keyAttack);
            storm(c);
            Object gyro = c.onClient(mc -> Mod.enumValue("abilitycooldown.ItemAbility", "GYROKINETIC_WAND_LEFT"));
            c.waitUntil("the Gravity Storm timer after his own left click", mc -> (Boolean) Mod.staticCall(ST, "isOnCooldown", gyro), 40);
        } finally {
            c.hx().give(0, "minecraft:air");
        }
    }
}
