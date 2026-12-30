package dev.testkit.gametest;

import dev.testkit.compat.McCompat;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** The sim's secret bats appear where Hypixel spawns them, not where the room database lists them. */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimBatSpot1229Tests implements FabricClientGameTest {

    private static final String NAME = "1229-sim-batspot";
    private static final String BUILDER = "com.killer560.hub.roomsim.SimBuilder";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String SIM_SECRET_ITEMS = "com.killer560.hub.roomsim.SimSecretItems";
    private static final String FRAME = "com.killer560.hub.autoroutes.RouteCoords$Frame";
    private static final String COORDS = "com.killer560.hub.autoroutes.RouteCoords";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        ctx.waitTicks(20);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);
        try {
            // room, the spot the bat spawns on Hypixel (from real clears), room-relative
            check(ctx, "Water", 12, 67, 5);
            check(ctx, "Dome", 25, 73, 25);
            check(ctx, "Market", 8, 63, 47);
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimState", "leave",
                    new Class<?>[]{}, new Object[]{}));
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
        }
        System.out.println("[" + NAME + "] PASS");
    }

    private static void check(ClientGameTestContext ctx, String room, int x, int y, int z) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(BUILDER, "buildSingleRoom",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, room})));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
        ctx.waitFor(mc -> ModUnderTest.staticCall(FRAME, "current") != null, 1200);
        ctx.waitTicks(40);
        Vec3 want = ctx.computeOnClient(mc -> {
            Object frame = ModUnderTest.staticCall(FRAME, "current");
            return (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                    double.class, double.class}, new Object[]{frame, x + 0.5, y + 0.5, z + 0.5});
        });
        @SuppressWarnings("unchecked")
        List<BlockPos> pending = ctx.computeOnClient(mc ->
                (List<BlockPos>) ModUnderTest.staticCall(SIM_SECRET_ITEMS, "pendingBats"));
        System.out.println("[" + NAME + "] " + room + ": bats pending " + pending + ", want " + BlockPos.containing(want));
        if (pending.stream().noneMatch(p -> p.closerThan(BlockPos.containing(want), 1.5))) {
            throw new AssertionError(room + ": no secret bat at " + BlockPos.containing(want) + " (where Hypixel spawns it), "
                    + "pending " + pending);
        }
    }
}
