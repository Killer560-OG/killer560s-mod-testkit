package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/** The walk up a ladder (mod overgrown-walk-1229) and where a picked-up key lay (mod ac-leftover-key-1229). */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimWalkKey1229Tests implements FabricClientGameTest {

    private static final String LADDER = "1897-sim-walk-ladder";
    private static final String KEY = "1898-sim-key-ownpickup";
    private static final String BUILDER = "com.killer560.hub.roomsim.SimBuilder";
    private static final String SIM_LEVERS = "com.killer560.hub.roomsim.SimRoomLevers";
    private static UUID playerId;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        boolean ladder = !Scenario.skip(LADDER);
        boolean key = !Scenario.skip(KEY);
        if (!ladder && !key) {
            return;
        }
        ModUnderTest.require("killer560smod");
        List<String> failures = new ArrayList<>();
        if (ladder) {
            run(ctx, LADDER, this::caseWalkLadder, failures);
        }
        if (key) {
            run(ctx, KEY, this::caseKeyOwnPickup, failures);
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimState", "leave"));
        ctx.runOnClient(mc -> mc.execute(() -> {
            if (mc.level != null) {
                mc.level.disconnect(net.minecraft.network.chat.Component.literal("scenario over"));
                mc.disconnectWithSavingScreen();
            }
        }));
        ctx.waitFor(mc -> mc.level == null && mc.getSingleplayerServer() == null, 1200);
        ctx.runOnClient(mc -> mc.execute(() ->
                McCompat.setScreen(mc, new net.minecraft.client.gui.screens.TitleScreen())));
        ctx.waitFor(mc -> McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.TitleScreen);
        if (!failures.isEmpty()) {
            throw new AssertionError(String.join("; ", failures));
        }
    }

    private static void run(ClientGameTestContext ctx, String name, java.util.function.Consumer<ClientGameTestContext> body,
                            List<String> failures) {
        try {
            body.accept(ctx);
            System.out.println("[" + name + "] PASS");
        } catch (Throwable t) {
            System.out.println("[" + name + "] FAIL: " + t);
            failures.add(name + ": " + t.getMessage());
        }
    }

    /**
     * The walk to Overgrown Chains' ledge item falls to the slab floor and has to climb the ladder a block above it
     * (mod overgrown-walk-1229). Standing under the ladder with nothing to walk toward, origin presses no key: STUCK.
     */
    private void caseWalkLadder(ClientGameTestContext ctx) {
        build(ctx, "Overgrown Chains");
        String walk = "com.killer560.hub.pathfinding.ShortWalk";
        BlockPos from = capW(ctx, "Overgrown Chains", 3, 79, 2);
        BlockPos goal = capW(ctx, "Overgrown Chains", 3, 81, 5);
        tp(ctx, from.getX() + 0.5, from.getY(), from.getZ() + 0.5, 0f, 0f);
        ctx.waitTicks(20);
        check(ctx.computeOnClient(mc -> {
            Object plan = ModUnderTest.staticCall(walk, "plan", new Class<?>[]{net.minecraft.world.level.Level.class,
                    net.minecraft.client.player.LocalPlayer.class, BlockPos.class, java.util.function.Predicate.class},
                    new Object[]{mc.level, mc.player, goal, null});
            if (plan == null) return false;
            ModUnderTest.staticCall(walk, "start", new Class<?>[]{plan.getClass(), String.class,
                    boolean.class}, new Object[]{plan, "testkit", false});
            return true;
        }), "no walk planned to the ledge");
        String status = "WALKING";
        int ticks = 0;
        double low = from.getY();
        while (status.equals("WALKING") && ticks < 200) {
            status = ctx.computeOnClient(mc -> String.valueOf(ModUnderTest.staticCall(walk, "tick",
                    new Class<?>[]{net.minecraft.world.level.Level.class, net.minecraft.client.player.LocalPlayer.class,
                            java.util.function.Consumer.class},
                    new Object[]{mc.level, mc.player, (java.util.function.Consumer<Float>) mc.player::setYRot})));
            ctx.waitTicks(1);
            ticks++;
            low = Math.min(low, ctx.computeOnClient(mc -> mc.player.getY()));
        }
        double y = ctx.computeOnClient(mc -> mc.player.getY());
        say("walk ladder: " + status + " after " + ticks + " tick(s), lowest y " + low + ", ends at y " + y
                + " (from " + from.toShortString() + " to " + goal.toShortString() + ")");
        check(status.equals("ARRIVED"), "the walk ended " + status + " at y " + y);
        check(y >= goal.getY() - 0.1, "he is not on the ledge: y " + y);
    }

    /**
     * His "has obtained" line is about the key that lay there, not about where he stands: he picks a key up from 6 blocks,
     * so an earlier room's leftover taken from the next room counted as that room's (mod ac-leftover-key-1229). A stand
     * 4 blocks away, then the line: the pickup's place is the stand's. Origin gives where he stands: FAIL.
     */
    private void caseKeyOwnPickup(ClientGameTestContext ctx) {
        build(ctx, "Bridges");
        BlockPos feet = ctx.computeOnClient(mc -> mc.player.blockPosition());
        String keys = "com.killer560.hub.doorkeys.DungeonKeys";
        onServer(ctx, (level, sp) -> {
            net.minecraft.world.entity.decoration.ArmorStand stand = new net.minecraft.world.entity.decoration.ArmorStand(
                    level, feet.getX() + 4.5, feet.getY(), feet.getZ() + 0.5);
            stand.setCustomName(net.minecraft.network.chat.Component.literal("Wither Key"));
            stand.setNoGravity(true);
            level.addFreshEntity(stand);
            return null;
        });
        ctx.waitTicks(20);
        int before = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(keys, "ownPickups"));
        onServer(ctx, (level, sp) -> {
            sp.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                    sp.getGameProfile().name() + " has obtained Wither Key!"));
            return null;
        });
        ctx.waitTicks(10);
        double[] at = ctx.computeOnClient(mc -> {
            Object v = ModUnderTest.staticCall(keys, "ownPickupAt");
            int n = (Integer) ModUnderTest.staticCall(keys, "ownPickups") - before;
            net.minecraft.world.phys.Vec3 p = (net.minecraft.world.phys.Vec3) v;
            return new double[]{n, p == null ? 0 : p.x, p == null ? 0 : p.z};
        });
        say("key own pickup: " + (int) at[0] + " counted, at " + at[1] + ", " + at[2] + "; he stands at " + feet.toShortString());
        check(at[0] == 1, "his pickup line was not counted: " + (int) at[0]);
        check(Math.abs(at[1] - (feet.getX() + 4.5)) < 0.6 && Math.abs(at[2] - (feet.getZ() + 0.5)) < 0.6,
                "the pickup was placed at " + at[1] + ", " + at[2] + ", not where the key lay");
    }

    /** Builds one room on its own (from the title screen or in the open sim) and waits until he stands in it. */
    private static void build(ClientGameTestContext ctx, String room) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(BUILDER, "buildSingleRoom",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, room})));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
        int landed = -1;
        for (int t = 0; t < 1800; t++) {
            boolean ok = ctx.computeOnClient(mc -> mc.player != null && mc.player.onGround()
                    && !mc.level.getBlockState(mc.player.blockPosition().below()).isAir());
            if (ok) {
                landed = t;
                break;
            }
            ctx.waitTicks(1);
        }
        check(landed >= 0, "the client never stood in " + room);
        ctx.waitTicks(20);
        playerId = ctx.computeOnClient(mc -> mc.player.getUUID());
        say("built " + room + " (stood after " + landed + " ticks)");
    }

    /** Server teleport to world feet (x, y, z) with this yaw/pitch, the client turned the same way. */
    private static void tp(ClientGameTestContext ctx, double x, double y, double z, float yaw, float pitch) {
        onServer(ctx, (level, sp) -> {
            sp.teleportTo(level, x, y, z, java.util.Set.<net.minecraft.world.entity.Relative>of(), yaw, pitch, false);
            return null;
        });
        ctx.runOnClient(mc -> {
            mc.player.setYRot(yaw);
            mc.player.setXRot(pitch);
        });
        ctx.waitTicks(5);
    }

    /** World position of a capture-local block of the built room (SimRoomLevers.capturedWorld, the rules' transform). */
    private static BlockPos capW(ClientGameTestContext ctx, String room, int x, int y, int z) {
        BlockPos p = ctx.computeOnClient(mc -> (BlockPos) ModUnderTest.staticCall(SIM_LEVERS, "capturedWorld",
                new Class<?>[]{String.class, int.class, int.class, int.class}, new Object[]{room, x, y, z}));
        check(p != null, room + " is not placed");
        return p;
    }

    private static <T> T onServer(ClientGameTestContext ctx, java.util.function.BiFunction<ServerLevel, ServerPlayer, T> f) {
        AtomicReference<Object[]> box = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID id = playerId != null ? playerId : mc.player.getUUID();
            server.execute(() -> {
                try {
                    box.set(new Object[]{f.apply(server.overworld(), server.getPlayerList().getPlayer(id)), null});
                } catch (Throwable t) {
                    box.set(new Object[]{null, t});
                }
            });
        });
        ctx.waitFor(mc -> box.get() != null, 400);
        if (box.get()[1] != null) {
            throw new AssertionError("server task threw", (Throwable) box.get()[1]);
        }
        return (T) box.get()[0];
    }

    private static void check(boolean ok, String why) {
        if (!ok) {
            throw new AssertionError(why);
        }
    }

    private static void say(String s) {
        System.out.println("[SimWalkKey1229] " + s);
    }
}
