package dev.testkit.gametest;

import dev.testkit.harness.PacketWatch;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;

import static dev.testkit.gametest.SimKit.direction;

/**
 * {@code 1230-grim-water-walk} (water-walk-1230): Auto Water Board's walk between levers against GrimAC, with the other
 * actions of a tick beside it: a lever click the tick the walk ends, an item use, a hotbar swap, a server teleport and his
 * own attack and use in a walking tick. Each walk must move him and end; a lever must be powered and uses must go out.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class GrimWaterWalk1230Tests implements FabricClientGameTest {

    private static final String NAME = "1230-grim-water-walk";
    private static final String AUTO = "com.killer560.hub.autopuzzles.AutoWater";
    private static final String UTIL = "com.killer560.hub.autopuzzles.AutoPuzzleUtil";
    private static final int Y = 151;
    private static final int X = -900;
    private static final int Z = -300;

    private enum Act { CLICK, USE, SWAP, TELEPORT, HIS_ATTACK, HIS_USE }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(NAME, "Auto Water Board is cheat build only");
            return;
        }
        ModUnderTest.require("killer560smod");
        BlockPos lever = new BlockPos(X, Y + 1, Z + 10);
        BlockPos floor = new BlockPos(X, Y - 1, Z + 7); // stands 8 blocks from the start, the lever 3 past it
        Scenario.labelServerAs("localhost.p3sim.net:25565");
        Scenario.run(ctx, NAME,
                (server, scenario) -> TestMap.on(server)
                        .platform(X, Y - 1, Z, 20)
                        .walls(5)
                        .catchFloor(120)
                        .survival()
                        .clearInventory()
                        .give("stick", 2)
                        .skyblockSidebar("F7")
                        .command("fill " + (X - 2) + " " + Y + " " + (Z + 11) + " " + (X + 2) + " " + (Y + 3) + " " + (Z + 11) + " minecraft:stone")
                        .command("setblock " + lever.getX() + " " + lever.getY() + " " + lever.getZ() + " minecraft:lever[face=wall,facing=north]")
                        .spawn(X + 0.5, Z - 0.5, 0f)
                        .build(),
                (server, scenario) -> {
                    scenario.assertDetectorWorks();
                    ctx.waitTicks(30);
                    PacketWatch.start();
                    for (Act act : Act.values()) {
                        server.command("tp @a " + (X + 0.5) + " " + Y + " " + (Z - 0.5));
                        ctx.waitTicks(30);
                        walk(ctx, server, scenario, act, floor, lever);
                    }
                    ctx.waitTicks(10);
                    PacketWatch.stop();
                    scenario.log(PacketWatch.summary());
                    if (!ctx.computeOnClient(mc -> mc.level.getBlockState(lever).getValue(LeverBlock.POWERED))) {
                        throw new AssertionError("the lever clicked as the walk ended is not powered");
                    }
                    if (PacketWatch.itemUses() < 2) {
                        throw new AssertionError("only " + PacketWatch.itemUses() + " item use(s) went out");
                    }
                });
    }

    private static void walk(ClientGameTestContext ctx, TestServer server, Scenario scenario, Act act, BlockPos floor, BlockPos lever) {
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
        Vec3 from = ctx.computeOnClient(mc -> mc.player.position());
        boolean started = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AUTO, "walkForTest",
                new Class<?>[]{BlockPos.class}, new Object[]{floor}));
        if (!started) {
            throw new AssertionError(act + ": the walk did not start from " + from);
        }
        boolean acted = false;
        int ticks = 0;
        for (boolean walking = true; walking && ticks < 200; ticks++) {
            ctx.waitTick();
            boolean mid = ticks == 2;
            if (mid && (act == Act.HIS_ATTACK || act == Act.HIS_USE)) {
                ctx.runOnClient(mc -> net.minecraft.client.KeyMapping.click(
                        (act == Act.HIS_ATTACK ? mc.options.keyAttack : mc.options.keyUse).getDefaultKey()));
                acted = true;
            }
            walking = ctx.computeOnClient(mc -> {
                boolean on = (Boolean) ModUnderTest.staticCall(AUTO, "walkTickForTest");
                if (mid && act == Act.USE && !(Boolean) ModUnderTest.staticCall(UTIL, "useItemRotated", new Class<?>[]{
                        Minecraft.class, LocalPlayer.class, float.class, float.class},
                        new Object[]{mc, mc.player, mc.player.getYRot(), mc.player.getXRot()})) {
                    throw new AssertionError("the use in a walking tick was held");
                } else if (mid && act == Act.SWAP) {
                    mc.player.getInventory().setSelectedSlot(1);
                }
                return on;
            });
            if (mid && act == Act.TELEPORT) {
                server.command("tp @a " + (X + 3.5) + " " + Y + " " + (Z + 1.5));
            }
            acted |= mid;
            if (!walking && act == Act.CLICK) {
                ctx.runOnClient(mc -> aim(mc, lever));
                ctx.waitTick();
                if (!ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AUTO, "leverClickForTest",
                        new Class<?>[]{BlockPos.class}, new Object[]{lever}))) {
                    throw new AssertionError("the lever click the tick after the walk was held");
                }
                acted = true;
            }
        }
        ctx.waitTicks(10);
        Vec3 to = ctx.computeOnClient(mc -> mc.player.position());
        scenario.log(String.format(Locale.ROOT, "%s: walked %.2f blocks in %d tick(s), at %.2f %.2f", act,
                from.distanceTo(to), ticks, to.x, to.z));
        if (!acted || from.distanceTo(to) < 2.0) {
            throw new AssertionError(act + ": the case did not act (walked " + from.distanceTo(to) + " blocks, acted " + acted + ")");
        }
    }

    private static void aim(Minecraft mc, BlockPos lever) {
        float[] d = direction(mc.player, Vec3.atCenterOf(lever), 1.62);
        ModUnderTest.staticCall(UTIL, "rotateCamera", new Class<?>[]{LocalPlayer.class, float.class, float.class},
                new Object[]{mc.player, d[0], d[1]});
    }
}
