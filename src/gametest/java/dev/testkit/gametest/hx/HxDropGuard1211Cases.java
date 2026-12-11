package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;

import static dev.testkit.gametest.hx.HxKit.*;

/** Ability Cooldowns' Block Drop On Cooldown (dropguard-1211): the drop key does nothing while the held ability item cools down. */
final class HxDropGuard1211Cases {

    private static final String CFG = "abilitycooldown.AbilityCooldownConfig";
    private static final String ST = "abilitycooldown.AbilityCooldownState";

    private HxDropGuard1211Cases() {
    }

    static void register(Session s) {
        s.test("1211-hx-dropguard-blocks", HxDropGuard1211Cases::blocks);
        s.test("1211-hx-dropguard-off-and-ready", HxDropGuard1211Cases::offAndReady);
    }

    private static void hold(Session c, int count, String id) {
        c.ctx().runOnClient(mc -> {
            ItemStack bow = new ItemStack(Items.BOW, count);
            CompoundTag tag = new CompoundTag();
            tag.putString("id", id);
            bow.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
            Mod.staticCall(ST, "reset");
            mc.player.getInventory().setItem(0, bow);
            mc.player.getInventory().setSelectedSlot(0);
        });
    }

    private static int held(Session c) {
        return c.onClient(mc -> mc.player.getMainHandItem().getCount());
    }

    private static void startCooldown(Session c) {
        send(c, "overlay.ability-ender-warp");
        Object ender = c.onClient(mc -> Mod.enumValue("abilitycooldown.ItemAbility", "ENDER_BOW"));
        c.waitUntil("Ender Bow cooldown started", mc -> (Boolean) Mod.staticCall(ST, "isOnCooldown", ender), 40);
    }

    private static void dropKey(Session c) throws Exception {
        c.ctx().getInput().pressKey(o -> o.keyDrop);
        c.ctx().waitTicks(4);
    }

    private static Settings settings(Session c, boolean guard) {
        return new Settings(c).with(CFG, "Enabled", true).with(CFG, "ActionBarDetection", true)
                .with(CFG, "DungeonOnly", false).with(CFG, "DropGuard", guard);
    }

    /** Guard on, cooldown running: the press is swallowed and the stack stays whole. */
    private static void blocks(Session c) throws Exception {
        try (Settings set = settings(c, true)) {
            c.check(!c.onClient(mc -> (Boolean) Mod.staticCall("secrets.DungeonState", "isInDungeon")), "fixture is in a dungeon");
            hold(c, 3, "ENDER_BOW");
            startCooldown(c);
            dropKey(c);
            int after = held(c);
            c.note("held after the drop key, guard on and cooling down: " + after);
            c.check(after == 3, "the drop key still dropped (held " + after + ")");
        } finally {
            c.ctx().runOnClient(mc -> mc.player.getInventory().setItem(0, ItemStack.EMPTY));
        }
    }

    /** Control: guard off drops on cooldown; guard on with no cooldown running drops too. */
    private static void offAndReady(Session c) throws Exception {
        try {
            try (Settings set = settings(c, false)) {
                hold(c, 3, "ENDER_BOW");
                startCooldown(c);
                dropKey(c);
                c.check(held(c) == 2, "guard off: the drop key did not drop (held " + held(c) + ")");
            }
            try (Settings set = settings(c, true)) {
                hold(c, 3, "ENDER_BOW");
                dropKey(c);
                c.check(held(c) == 2, "guard on, no cooldown: the drop key did not drop (held " + held(c) + ")");
            }
        } finally {
            c.ctx().runOnClient(mc -> mc.player.getInventory().setItem(0, ItemStack.EMPTY));
        }
    }
}
