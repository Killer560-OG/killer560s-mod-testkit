package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * secrettracker-1211: a chest, lever or skull click counts as a secret at once, and is taken back when the server never
 * shows it took (chest opened or loot out, lever flipped, skull gone) within AwaitEvents.CONFIRM_TICKS. An ignored click is
 * one that was injected with no packet sent; a confirmed one is a real use that the test server answers.
 */
final class HxSecretConfirm1211Cases {
    private static final String AWAIT = "autoroutes.AwaitEvents";
    private static final String MEMORY = "autoroutes.RouteRunMemory";
    private static final String AR_CFG = "autoroutes.AutoRoutesConfig";
    private static final BlockPos CHEST = new BlockPos(-417, 151, -422);
    private static final BlockPos LEVER = new BlockPos(-415, 151, -420);
    private static final BlockPos SKULL = new BlockPos(-419, 151, -420);

    private HxSecretConfirm1211Cases() {
    }

    static void register(Session s) {
        s.test("1211-ar-secretconfirm-ignored", c -> run(c, false));
        s.test("1211-ar-secretconfirm-confirmed", c -> run(c, true));
    }

    private static boolean remembered(Session c, BlockPos p) {
        return c.onClient(mc -> (Boolean) Mod.staticCall(MEMORY, "has", "block " + p.asLong()));
    }

    /** A counter of the branch's, 0 on a jar that has none (so the case fails on its remembered checks there). */
    private static int count(Session c, String what) {
        return c.onClient(mc -> {
            try {
                return (Integer) Mod.staticCall(AWAIT, what);
            } catch (AssertionError e) {
                return 0;
            }
        });
    }

    private static BlockHitResult hit(BlockPos p) {
        return new BlockHitResult(Vec3.atCenterOf(p), Direction.UP, p, false);
    }

    /** A click of ours on {@code p}: sent to the server for real, or only told to the mod (the server never hears it). */
    private static void click(Session c, BlockPos p, boolean real) {
        if (real) {
            c.server().command("tp @p -417.5 151 -419.5 facing " + (p.getX() + 0.5) + " " + (p.getY() + 0.5) + " "
                    + (p.getZ() + 0.5));
            c.ctx().waitTicks(5);
        }
        c.onClient(mc -> {
            if (real) {
                mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit(p));
            } else {
                Mod.staticCall(AWAIT, "onLocalBlockClick", hit(p));
            }
            return null;
        });
    }

    private static void run(Session c, boolean real) {
        // As the session's first case it finds the spot's chunk unloaded, where a setblock does nothing.
        c.server().command("tp @p -417.5 151 -419.5");
        c.waitUntil("the spot's chunk is loaded", mc -> mc.level.getChunkSource().hasChunk(CHEST.getX() >> 4, CHEST.getZ() >> 4)
                && mc.player.blockPosition().closerThan(CHEST, 16), 200);
        c.server().command("setblock -417 151 -422 minecraft:chest");
        c.server().command("setblock -415 150 -420 minecraft:stone");
        c.server().command("setblock -415 151 -420 minecraft:lever[face=floor,facing=north,powered=false]");
        c.server().command("setblock -419 151 -420 minecraft:player_head");
        try (Settings on = new Settings(c).with(AR_CFG, "Enabled", true)) {
            dungeon(c);
            c.server().command("tp @p -417.5 151 -419.5");
            c.waitUntil("the client sees chest, lever and skull", mc -> mc.level.getBlockState(CHEST).getBlock()
                    == net.minecraft.world.level.block.Blocks.CHEST && mc.level.getBlockState(LEVER).getBlock()
                    == net.minecraft.world.level.block.Blocks.LEVER && mc.level.getBlockState(SKULL).getBlock()
                    == net.minecraft.world.level.block.Blocks.PLAYER_HEAD && mc.player.position().distanceTo(
                    Vec3.atCenterOf(CHEST)) < 4, 100);
            c.ctx().runOnClient(mc -> Mod.staticCall(MEMORY, "reset"));
            int back = count(c, "unconfirmedBack");
            int ok = count(c, "confirmedClicks");
            click(c, SKULL, real);
            c.ctx().waitTicks(4);
            click(c, LEVER, real);
            c.ctx().waitTicks(4);
            click(c, CHEST, real);
            boolean counted = remembered(c, CHEST) && remembered(c, LEVER) && remembered(c, SKULL);
            c.check(counted, "the three clicks were not counted at once (a route waits no tick for the server)");
            c.ctx().waitTicks(130);
            c.onClient(mc -> {
                mc.player.closeContainer();
                return null;
            });
            boolean chest = remembered(c, CHEST);
            boolean lever = remembered(c, LEVER);
            boolean skull = remembered(c, SKULL);
            int backNow = count(c, "unconfirmedBack") - back;
            int okNow = count(c, "confirmedClicks") - ok;
            if (real) {
                c.check(chest && lever, "a confirmed chest or lever was taken back (chest " + chest + ", lever " + lever + ")");
                c.check(okNow >= 2, "the server's answer did not confirm the chest and lever (" + okNow + ")");
                c.check(!skull && backNow == 1, "the skull the server never took should be the one taken back (skull " + skull + ", back " + backNow + ")");
            } else {
                c.check(!chest && !lever && !skull, "an ignored click still counts (chest " + chest + ", lever " + lever
                        + ", skull " + skull + ")");
                c.check(backNow == 3 && okNow == 0, "taken back " + backNow + ", confirmed " + okNow + " (want 3 and 0)");
            }
            c.note((real ? "real" : "ignored") + " clicks: counted at once " + counted + "; after: chest " + chest + ", lever "
                    + lever + ", skull " + skull + "; confirmed " + okNow + ", taken back " + backNow);
        } finally {
            c.server().command("setblock -417 151 -422 minecraft:air");
            c.server().command("setblock -415 151 -420 minecraft:air");
            c.server().command("setblock -415 150 -420 minecraft:air");
            c.server().command("setblock -419 151 -420 minecraft:air");
            c.ctx().runOnClient(mc -> Mod.staticCall(MEMORY, "reset"));
        }
    }
}
