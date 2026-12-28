package dev.testkit.gametest.hx;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;

import com.google.gson.JsonObject;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;

/**
 * zpew-blockhalf-taken-1222: his click on a lever is still unpaired when a warp of Auto Clear's trips
 * ({@code 1222-hx-halftaken-clear}) or of a puzzle solver ({@code 1222-hx-halftaken-puzzle}) goes, and the block that warp's
 * look meets is a chest. A block half sent to it is taken by the chest (sneaking or not, as on Hypixel: dungeon.blockClicks),
 * and the use behind it warps nothing (three alpha warps, clicks 7 to 85 ticks old). The click is four ticks old here and takes no
 * use on Hypixel (use-halfclick-turntick-1223), so the use must go alone and at once: one warp, onto the chest, no click of the mod
 * taken. He looks at the lever he clicks: a forged look flags GrimAC's RotationPlace, whose buffer never drains, and then
 * every later click in the session flags.
 */
final class HxHalfTaken1222Cases {

    private static final double X0 = -424.5;
    private static final double Y = 151;
    private static final double Z0 = -420.5;
    private static final BlockPos CHEST = new BlockPos(-422, 151, -421);
    private static final BlockPos LEVER = new BlockPos(-425, 151, -423);
    /** From the crouched eye (1.27) to the chest's middle, 3 blocks ahead. */
    private static final float PITCH = (float) Math.toDegrees(Math.atan2(1.27 - 0.5, 3.0));

    private HxHalfTaken1222Cases() {
    }

    static void register(Session s) {
        s.test("1222-hx-halftaken-clear", c -> run(c, true));
        s.test("1222-hx-halftaken-puzzle", c -> run(c, false));
    }

    private static void run(Session c, boolean clear) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Clear and the auto puzzle solvers are cheat-only");
            return;
        }
        try {
            c.server().command("fill -426 150 -424 -400 150 -416 smooth_stone");
            c.server().command("fill -426 151 -424 -400 154 -416 air");
            c.server().command("setblock -422 151 -421 chest[facing=west]");
            c.server().command("setblock -425 151 -423 lever[face=floor,facing=north]");
            c.server().sync(10);
            c.hx().give(2, "minecraft:diamond_shovel[custom_data={id:\"ASPECT_OF_THE_VOID\",ethermerge:1,tuned_transmission:4},"
                    + "unbreakable={}]");
            c.hx().give(3, "minecraft:stick");
            c.hx().call("dungeon.abilities", "enabled", true);
            c.hx().call("dungeon.blockClicks", "on", true);
            pass(c, clear, 4);
        } finally {
            c.ctx().getInput().releaseKey(o -> o.keyShift);
            c.onClient(mc -> {
                if (mc.player.containerMenu != mc.player.inventoryMenu) {
                    mc.player.closeContainer();
                }
                return null;
            });
            c.hx().call("dungeon.blockClicks", "on", false);
            c.hx().call("dungeon.abilities", "enabled", false);
            c.hx().give(2, "minecraft:air");
            c.hx().give(3, "minecraft:air");
            c.server().command("setblock -422 151 -421 air");
            c.server().command("setblock -425 151 -423 air");
        }
    }

    /** One warp onto the chest, {@code age} ticks after his lever click with the stick. */
    private static void pass(Session c, boolean clear, int age) {
        c.onClient(mc -> {
            mc.player.getInventory().setSelectedSlot(3);
            return null;
        });
        c.server().command(String.format(Locale.ROOT, "tp @p %.2f %.2f %.2f -90 45", X0, Y, Z0));
        c.ctx().waitTicks(12);
        c.ctx().getInput().holdKey(o -> o.keyShift);
        c.ctx().waitTicks(8);
        Vec3 lever = Vec3.atBottomCenterOf(LEVER).add(0, 0.1, 0);
        c.onClient(mc -> {
            Vec3 d = lever.subtract(mc.player.getEyePosition());
            mc.player.setYRot((float) Math.toDegrees(Math.atan2(-d.x, d.z)));
            mc.player.setXRot((float) -Math.toDegrees(Math.atan2(d.y, d.horizontalDistance())));
            return null;
        });
        c.ctx().waitTicks(3); // the server hears that look, and it meets a block, so the unpaired click matters
        JsonObject before = c.hx().call("dungeon.stats").getAsJsonObject();
        c.onClient(mc -> {
            mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                    new BlockHitResult(lever, Direction.UP, LEVER, false));
            McCompat.swingArm(mc.player);
            return null;
        });
        c.ctx().waitTicks(age);
        c.onClient(mc -> {
            mc.player.getInventory().setSelectedSlot(2);
            return null;
        });
        int ticks = 0;
        if (clear) {
            c.onClient(mc -> {
                Mod.staticCall("livemap.autoclear.ClearExecutor", "queueInteract", -90f, PITCH, new Vec3(X0, Y, Z0), CHEST,
                        new String[]{"ASPECT_OF_THE_VOID"});
                return null;
            });
        } else {
            while (ticks++ < 20 && !c.onClient(mc -> (Boolean) Mod.staticCall("autopuzzles.AutoPuzzleUtil", "useItemRotated",
                    mc, mc.player, -90f, PITCH))) {
                c.ctx().waitTick();
            }
        }
        c.ctx().waitTicks(25);
        JsonObject after = c.hx().call("dungeon.stats").getAsJsonObject();
        Vec3 end = c.onClient(mc -> mc.player.position());
        int clicks = after.get("clicksTaken").getAsInt() - before.get("clicksTaken").getAsInt();
        int uses = after.get("usesTaken").getAsInt() - before.get("usesTaken").getAsInt();
        int warps = after.get("etherwarps").getAsInt() - before.get("etherwarps").getAsInt();
        String got = String.format(Locale.ROOT, "click %d tick(s) old: clicks taken %d (his lever is 1), uses taken with them %d, "
                + "warps %d, standing at %.2f %.2f %.2f%s", age, clicks, uses, warps, end.x, end.y, end.z,
                clear ? "" : ", use on try " + ticks);
        c.note(got);
        c.check(clicks >= 1, "his lever click never reached the server (nothing tested): " + got);
        c.check(clicks == 1 && uses == 0, "the warp's block half went to the chest, which took the click: " + got);
        c.check(warps == 1 && Math.abs(end.x + 421.5) < 0.1 && Math.abs(end.y - 151.875) < 0.1 && Math.abs(end.z - Z0) < 0.1,
                "want one warp onto the chest: " + got);
        c.check(clear || ticks == 1, "a click this old takes no use, so the warp must go at once: " + got);
        c.ctx().getInput().releaseKey(o -> o.keyShift);
    }
}
