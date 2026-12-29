package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/** The short walk's ladder climb in Overgrown Chains (mod overgrown-ladder-1229). */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimWalkLadder1229Tests implements FabricClientGameTest {

    private static final String LADDER = "1897-sim-walk-ladder";
    private static final String BUILDER = "com.killer560.hub.roomsim.SimBuilder";
    private static final String SIM_LEVERS = "com.killer560.hub.roomsim.SimRoomLevers";
    private static final String WALK = "com.killer560.hub.pathfinding.ShortWalk";
    private static final String ROOM = "Overgrown Chains";
    private static UUID playerId;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(LADDER)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        Throwable failed = null;
        try {
            caseWalkLadder(ctx);
            System.out.println("[" + LADDER + "] PASS");
        } catch (Throwable t) {
            System.out.println("[" + LADDER + "] FAIL: " + t);
            failed = t;
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimState", "leave"));
        ctx.runOnClient(mc -> mc.execute(() -> {
            if (mc.level != null) {
                mc.level.disconnect(net.minecraft.network.chat.Component.literal("scenario over"));
                mc.disconnectWithSavingScreen();
            }
        }));
        ctx.waitFor(mc -> mc.level == null && mc.getSingleplayerServer() == null, 1200);
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> mc.execute(() ->
                McCompat.setScreen(mc, new net.minecraft.client.gui.screens.TitleScreen())));
        ctx.waitFor(mc -> McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.TitleScreen);
        if (failed != null) {
            throw new AssertionError(failed.getMessage(), failed);
        }
    }

    /**
     * Auto Secret's walk to the item on Overgrown Chains' ledge (his 12-28 clear). The two ladders on the way up have a one
     * block gap between them, which no player climbs: origin plans across it, drops him to the slab floor and ends STUCK.
     * A walk is either not planned at all or gets him there. The ladders he can climb are still planned: up the lower one
     * and off its top, and down from the step into the pit.
     */
    private void caseWalkLadder(ClientGameTestContext ctx) {
        build(ctx, ROOM);
        BlockPos from = capW(ctx, ROOM, 3, 79, 2);
        BlockPos goal = capW(ctx, ROOM, 3, 81, 5);
        BlockPos pit = capW(ctx, ROOM, 3, 75, 5);
        BlockPos onLadder = capW(ctx, ROOM, 3, 77, 6);
        tp(ctx, from.getX() + 0.5, from.getY(), from.getZ() + 0.5, 0f, 0f);
        ctx.waitTicks(20);
        check(ctx.computeOnClient(mc -> mc.player.onGround()), "he is not standing on the step");
        check(plan(ctx, onLadder) != null, "no walk down into the pit and up the lower ladder");
        String points = plan(ctx, goal);
        say("walk ladder: from " + from.toShortString() + " to " + goal.toShortString() + " plan " + points);
        if (points == null) {
            ctx.waitTicks(10);
            check(ctx.computeOnClient(mc -> mc.player.getY()) >= from.getY() - 0.1, "he left the step with no walk planned");
            return;
        }
        ctx.runOnClient(mc -> {
            Object plan = planObject(mc.level, mc.player, goal);
            ModUnderTest.staticCall(WALK, "start", new Class<?>[]{plan.getClass(), String.class, boolean.class},
                    new Object[]{plan, "testkit", false});
        });
        String status = "WALKING";
        for (int ticks = 0; status.equals("WALKING") && ticks < 200; ticks++) {
            status = ctx.computeOnClient(mc -> String.valueOf(ModUnderTest.staticCall(WALK, "tick",
                    new Class<?>[]{net.minecraft.world.level.Level.class, net.minecraft.client.player.LocalPlayer.class,
                            java.util.function.Consumer.class},
                    new Object[]{mc.level, mc.player, (java.util.function.Consumer<Float>) mc.player::setYRot})));
            ctx.waitTicks(1);
        }
        double y = ctx.computeOnClient(mc -> mc.player.getY());
        check(status.equals("ARRIVED") && y >= goal.getY() - 0.1, "a walk was planned and ended " + status + " at y " + y
                + " (the ledge is at " + goal.getY() + ")");
    }

    private static Object planObject(net.minecraft.world.level.Level level, net.minecraft.client.player.LocalPlayer player,
                                     BlockPos goal) {
        return ModUnderTest.staticCall(WALK, "plan", new Class<?>[]{net.minecraft.world.level.Level.class,
                net.minecraft.client.player.LocalPlayer.class, BlockPos.class, java.util.function.Predicate.class},
                new Object[]{level, player, goal, null});
    }

    /** The planned walk as text, or null when there is none. */
    private static String plan(ClientGameTestContext ctx, BlockPos goal) {
        return ctx.computeOnClient(mc -> {
            Object plan = planObject(mc.level, mc.player, goal);
            return plan == null ? null : plan.toString();
        });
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
        System.out.println("[SimWalkLadder1229] " + s);
    }
}
