package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * His own right click on an entity beside a block click of a feature (holduse-others-1225): a block click and an entity
 * click in one server tick is experimental GrimAC MultiActionsF, so his waits one tick (run on default and experimental).
 * <ul>
 *   <li>1225-holduse-hx-secrettrigger: he looks at a chest, then flicks to an armor stand and right clicks while the
 *   Secret Triggerbot clicks the chest from the old pick.</li>
 *   <li>1225-holduse-hx-dooraura / -witherdoor: an armor stand in his crosshair in front of a wither door, his right click
 *   two ticks in three while the Auto Door Opener (Aura) / Auto Secret's opener clicks the door.</li>
 * </ul>
 */
final class HxHisUse1225Cases {

    private static final String TRIGGER = "secrettrigger.SecretTriggerbotConfig";
    private static final String OPENER = "autosecret.WitherDoorOpener";
    private static final String STAND = " {NoGravity:1b,Invulnerable:1b,Tags:[\"hisuse\"]}";

    private HxHisUse1225Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        s.test("1225-holduse-hx-secrettrigger", HxHisUse1225Cases::trigger);
        s.test("1225-holduse-hx-dooraura", HxHisUse1225Cases::doorAura);
        s.test("1225-holduse-hx-witherdoor", HxHisUse1225Cases::witherDoor);
    }

    private static void trigger(Session c) {
        int x = -417;
        int y = 151;
        int z = -421;
        HisUse h = null;
        try (HxKit.Settings d = HxTriggerDelayCases.dungeon(c);
             HxKit.Settings on = new HxKit.Settings(c).with(TRIGGER, "Enabled", true).with(TRIGGER, "SwapEnabled", false)
                     .with(TRIGGER, "DelayMs", 0).with(TRIGGER, "CooldownMs", 0)) {
            c.hx().call("dungeon.tp", "x", -419.5, "y", 151.0, "z", -419.5, "yaw", 0f, "pitch", -90f);
            c.server().command("setblock " + x + " " + (y + 1) + " " + z + " stone");
            c.server().command("setblock " + x + " " + y + " " + z + " chest");
            c.server().command("summon armor_stand -419.5 151 -418.0" + STAND);
            c.waitUntil("the client to have the chest", mc -> mc.level.getBlockState(new BlockPos(x, y, z))
                    .is(net.minecraft.world.level.block.Blocks.CHEST), 100);
            c.ctx().waitTicks(10);
            h = HisUse.start(c, p -> {
            });
            for (int i = 0; i < 10; i++) {
                h.flick(new Vec3(x + 0.5, y + 0.4, z + 0.5), new Vec3(-419.5, 152.0, -418.0));
                c.ctx().waitTicks(8);
                c.onClient(mc -> {
                    mc.player.setXRot(-90f);
                    return null;
                });
                c.hx().chat("\u00a7cThat chest is locked!"); // the chest may be clicked again on the next look
                c.ctx().waitTicks(8);
            }
            h.judge("Secret Triggerbot", "use_item_on", 4);
        } finally {
            if (h != null) {
                h.stop();
            }
            c.server().command("kill @e[tag=hisuse]");
            c.server().command("fill " + x + " " + y + " " + z + " " + x + " " + (y + 1) + " " + z + " air");
            c.hx().call("dungeon.tp", "x", -419.5, "y", 151.0, "z", -419.5, "yaw", 0f, "pitch", 0f);
        }
    }

    private static void doorAura(Session c) {
        HisUse h = null;
        try (HxKit.Settings d = HxTriggerDelayCases.dungeon(c); HxKit.Settings on = HxDoorAura1213Cases.settings(c, 100)) {
            c.server().command("summon armor_stand " + (HxTriggerDelayCases.DX + 0.5) + " 69 "
                    + (HxTriggerDelayCases.DZ - 1.2) + STAND);
            HxDoorAura1213Cases.door(c, 2.5, 0f, 0f);
            c.waitUntil("the stand under his crosshair", mc -> mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult, 100);
            h = HisUse.pattern(c, "AA.");
            c.hx().chat(HxKit.self(c) + " has obtained Wither Key!");
            c.ctx().waitTicks(60);
            h.judge("Auto Door Opener (Aura)", "use_item_on", 3);
        } finally {
            if (h != null) {
                h.stop();
            }
            c.hx().chat(HxKit.self(c) + " opened a WITHER door!");
            HxTriggerDelayCases.clearDoor(c);
            c.server().command("kill @e[tag=hisuse]");
            c.hx().call("dungeon.tp", "x", -419.5, "y", 151.0, "z", -419.5, "yaw", 0f, "pitch", 0f);
        }
    }

    private static void witherDoor(Session c) {
        BlockPos lock = null;
        HisUse h = null;
        try {
            lock = HxAcDoorOnly1115Cases.stage(c, false);
            BlockPos at = lock;
            c.server().command("summon armor_stand " + (at.getX() + 0.5) + " 69 " + (at.getZ() + 1.9) + STAND);
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(4);
                return null;
            });
            c.waitUntil("the stand under his crosshair", mc -> mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult, 100);
            h = HisUse.pattern(c, "AA.");
            for (int i = 0; i < 10; i++) {
                c.onClient(mc -> {
                    Mod.staticCall(OPENER, "click", at, false);
                    return null;
                });
                c.ctx().waitTicks(8 + i % 3);
            }
            h.judge("Auto Secret door opener", "use_item_on", 6);
        } finally {
            if (h != null) {
                h.stop();
            }
            c.server().command("kill @e[tag=hisuse]");
            if (lock != null) {
                HxAcDoorOnly1115Cases.clean(c, lock);
            }
        }
    }
}
