package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 1231-sim-ew-tripwire: on Hypixel the etherwarp ray stops on a tripwire HOOK and puts him on it (4 of 4 recorded casts),
 * passes tripwire string, and still lands under a hook in the head space. Each station stands him at a lane's west end,
 * aims at a two-high wall 8 blocks on and presses USE; TeleportUtils, the overlay and the sim's server must agree on the
 * block.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimTripwireEw1231Tests implements FabricClientGameTest {

    private static final String NAME = "1231-sim-ew-tripwire";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_ITEMS = "com.killer560.hub.roomsim.SimItems";
    private static final String EW = "com.killer560.hub.etherwarpoverlay.EtherwarpOverlayFeature";
    private static final String EWC = "com.killer560.hub.etherwarpoverlay.EtherwarpOverlayConfig";
    private static final String TP = "com.killer560.hub.livemap.autoclear.TeleportUtils";

    private static final int X0 = 2000;
    private static final int Y = 150;
    private static final int Z0 = 2000;
    private static final double SNEAK_EYE = 1.27;

    /** One lane: the thin block, its place (blocks along the lane, up from the floor) and the block the warp must land on. */
    private record Station(String name, String thin, int thinDx, int thinDy, int wantDx) {
    }

    private static final List<Station> STATIONS = List.of(
            new Station("hook-in-line", "tripwire_hook", 4, 1, 4),
            new Station("string-in-line", "tripwire", 4, 1, 8),
            new Station("hook-over-landing", "tripwire_hook", 8, 3, 8));

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(20);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        List<String> failures = new ArrayList<>();
        try (TestSingleplayerContext sp = ctx.worldBuilder().create()) {
            try {
                body(ctx, sp, failures);
            } catch (Throwable t) {
                failures.add("scenario threw: " + t);
                t.printStackTrace(System.out);
            } finally {
                ctx.getInput().releaseKey(o -> o.keyShift);
                ctx.runOnClient(mc -> {
                    try {
                        ModUnderTest.staticCall(SIM_STATE, "leave", new Class<?>[]{}, new Object[]{});
                    } catch (Throwable ignored) {
                        // cleanup never replaces the verdict
                    }
                });
            }
        }
        if (!failures.isEmpty()) {
            for (String f : failures) {
                println("FAIL " + f);
            }
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        println("PASS");
    }

    private static int laneZ(int i) {
        return Z0 + 4 * i;
    }

    private static void body(ClientGameTestContext ctx, TestSingleplayerContext sp, List<String> failures) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class},
                new Object[]{"gametest"}));
        boolean canAct = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(SIM_STATE, "canAct",
                new Class<?>[]{Minecraft.class}, new Object[]{mc}));
        if (!canAct) {
            failures.add("SimState.canAct is false - the sim would not answer the etherwarp");
            return;
        }
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(EWC), "setEnabled", true));
        sp.getServer().runOnServer(server -> {
            var level = server.overworld();
            for (int x = X0 - 4; x <= X0 + 12; x++) {
                for (int z = Z0 - 3; z <= laneZ(STATIONS.size()) + 3; z++) {
                    level.setBlockAndUpdate(new BlockPos(x, Y - 1, z), Blocks.STONE.defaultBlockState());
                    for (int y = Y; y <= Y + 5; y++) {
                        level.setBlockAndUpdate(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState());
                    }
                }
            }
            for (int i = 0; i < STATIONS.size(); i++) {
                Station s = STATIONS.get(i);
                int z = laneZ(i);
                level.setBlockAndUpdate(new BlockPos(X0 + 8, Y, z), Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(new BlockPos(X0 + 8, Y + 1, z), Blocks.STONE.defaultBlockState());
                // Clients only and no shape update: neither needs a support, and a popped hook would prove nothing.
                level.setBlock(new BlockPos(X0 + s.thinDx(), Y + s.thinDy(), z), block(s.thin()), 2 | 16);
            }
        });
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ITEMS, "give",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, "ASPECT_OF_THE_VOID"}));
        ctx.waitTicks(20);
        int slot = ctx.computeOnClient(mc -> {
            for (int i = 0; i < 9; i++) {
                var data = mc.player.getInventory().getItem(i).get(DataComponents.CUSTOM_DATA);
                if (data != null && "ASPECT_OF_THE_VOID".equals(data.copyTag().getStringOr("id", ""))) {
                    mc.player.getInventory().setSelectedSlot(i);
                    return i;
                }
            }
            return -1;
        });
        if (slot < 0) {
            failures.add("the sim did not give an Aspect of the Void");
            return;
        }
        for (int i = 0; i < STATIONS.size(); i++) {
            station(ctx, sp, STATIONS.get(i), laneZ(i), failures);
        }
    }

    private static void station(ClientGameTestContext ctx, TestSingleplayerContext sp, Station s, int z,
                                List<String> failures) {
        double sx = X0 + 0.5;
        double sz = z + 0.5;
        ctx.getInput().releaseKey(o -> o.keyShift);
        sp.getServer().runOnServer(server -> {
            var p = server.getPlayerList().getPlayers().get(0);
            p.teleportTo(server.overworld(), sx, Y, sz, Set.of(), -90f, 0f, false);
        });
        boolean there = false;
        for (int t = 0; t < 1200 && !there; t++) {
            ctx.waitTicks(1);
            there = ctx.computeOnClient(mc -> mc.player != null && Math.abs(mc.player.getX() - sx) < 0.05
                    && Math.abs(mc.player.getZ() - sz) < 0.05 && Math.abs(mc.player.getY() - Y) < 0.01
                    && mc.player.onGround() && !mc.level.getBlockState(BlockPos.containing(sx, Y - 1, sz)).isAir());
        }
        if (!there) {
            failures.add(s.name() + ": never stood at the lane start");
            return;
        }
        BlockPos thin = new BlockPos(X0 + s.thinDx(), Y + s.thinDy(), z);
        if (!ctx.computeOnClient(mc -> mc.level.getBlockState(thin).is(block(s.thin()).getBlock()))) {
            failures.add(s.name() + ": the " + s.thin() + " is not there");
            return;
        }
        ctx.getInput().holdKey(o -> o.keyShift);
        for (int t = 0; t < 40 && !ctx.computeOnClient(mc -> mc.player.isCrouching()); t++) {
            ctx.waitTicks(1);
        }
        ctx.waitTicks(4);
        float pitch = (float) Math.toDegrees(Math.atan2(SNEAK_EYE - 1.5, 7.5));
        ctx.runOnClient(mc -> {
            mc.player.setYRot(-90f);
            mc.player.setXRot(pitch);
            mc.player.yRotO = -90f;
            mc.player.xRotO = pitch;
        });
        ctx.waitTicks(5);
        String outcome = ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall(EW, "lastOutcome"));
        String predicted = ctx.computeOnClient(mc -> {
            Vec3 eye = new Vec3(mc.player.getX(), mc.player.getY() + SNEAK_EYE, mc.player.getZ());
            Vec3 look = (Vec3) ModUnderTest.staticCall(TP, "getLook", new Class<?>[]{float.class, float.class},
                    new Object[]{mc.player.getYRot(), mc.player.getXRot()});
            Vec3 end = eye.add(look.scale(57.0));
            Object r = ModUnderTest.staticCall(TP, "traverseVoxels", new Class<?>[]{double.class, double.class,
                    double.class, double.class, double.class, double.class, boolean.class},
                    new Object[]{eye.x, eye.y, eye.z, end.x, end.y, end.z, true});
            return String.valueOf(r);
        });
        double[] before = serverPos(sp);
        ctx.getInput().pressKey(o -> o.keyUse);
        double[] landed = null;
        for (int t = 0; t < 20 && landed == null; t++) {
            ctx.waitTicks(1);
            double[] now = serverPos(sp);
            if (Math.abs(now[0] - before[0]) + Math.abs(now[2] - before[2]) > 1.0) {
                landed = now;
            }
        }
        ctx.waitTicks(25);
        ctx.getInput().releaseKey(o -> o.keyShift);

        int tx = X0 + s.wantDx();
        int ty = Y + 1;
        double feet = ty + 1.05;
        println(String.format(Locale.ROOT, "%s: overlay '%s' | TeleportUtils %s | server landing %s | want block %d, %d, "
                + "%d", s.name(), outcome, predicted, landed == null ? "none" : String.format(Locale.ROOT,
                "(%.4f, %.4f, %.4f)", landed[0], landed[1], landed[2]), tx, ty, z));
        if (!outcome.equals("drawn " + tx + ", " + ty + ", " + z + " ok")) {
            failures.add(s.name() + ": the overlay said '" + outcome + "', expected block " + tx + ", " + ty + ", " + z);
        }
        if (!predicted.contains("succeeded=true") || !predicted.contains("x=" + tx + ", y=" + ty + ", z=" + z)) {
            failures.add(s.name() + ": TeleportUtils predicted " + predicted + ", expected block x " + tx);
        }
        if (landed == null || Math.abs(landed[0] - (tx + 0.5)) > 1e-6 || Math.abs(landed[2] - sz) > 1e-6
                || Math.abs(landed[1] - feet) > 1e-6) {
            failures.add(String.format(Locale.ROOT, "%s: the sim put him at %s, not on block x %d", s.name(),
                    landed == null ? "nowhere" : landed[0] + ", " + landed[1] + ", " + landed[2], tx));
        }
    }

    /** By id: one name for 26.2 and 26.3. */
    private static BlockState block(String id) {
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK
                .getValue(net.minecraft.resources.Identifier.withDefaultNamespace(id)).defaultBlockState();
    }

    private static double[] serverPos(TestSingleplayerContext sp) {
        return sp.getServer().computeOnServer(server -> {
            var p = server.getPlayerList().getPlayers().get(0);
            return new double[]{p.getX(), p.getY(), p.getZ()};
        });
    }

    private static void println(String line) {
        System.out.println("[" + NAME + "] " + line);
    }
}
