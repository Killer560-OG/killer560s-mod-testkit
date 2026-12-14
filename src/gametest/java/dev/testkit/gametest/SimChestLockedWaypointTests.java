package dev.testkit.gametest;

import dev.testkit.compat.McCompat;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.List;
import static dev.testkit.gametest.SimKit.copyDir;

/**
 * 98-chest-locked-waypoint (mod branch burn1212-chestwp): a secret chest's waypoint went on the click and never came
 * back when Hypixel answered "That chest is locked!". Clicks a chest waypoint of a sim Chambers (the client's use-block
 * event only), then sends the line as the server does: a player's copy changes nothing, Hypixel's brings the box back,
 * and a chest with no locked line stays gone.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimChestLockedWaypointTests implements FabricClientGameTest {

    private static final String NAME = "98-chest-locked-waypoint";
    private static final String CFG = "com.killer560.hub.secretwaypoints.SecretWaypointsConfig";
    private static final String BUILDER = "com.killer560.hub.roomsim.SimBuilder";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";

    private static final String SOURCE_ROOMS = ModUnderTest.instanceConfig(Machine.roomsConfigDir(), "killer560smod-rooms");

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        ctx.waitTicks(20);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (copyDir(SOURCE_ROOMS, "killer560smod-rooms", ".json") < 20 || Scenario.ensureRoomDatabase(ctx) == 0) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);
        Object cfg = ModUnderTest.config(CFG);
        boolean wasEnabled = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.call(cfg, "isEnabled",
                new Class<?>[]{}, new Object[]{}));
        try {
            ctx.runOnClient(mc -> ModUnderTest.set(cfg, "setEnabled", true));
            play(ctx);
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.set(cfg, "setEnabled", wasEnabled));
            SimCryptWaypointTests.teardown(ctx);
        }
    }

    private void play(ClientGameTestContext ctx) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(BUILDER, "buildSingleRoom",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, "Chambers"})));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
        for (int t = 0; t < 1800 && SimCryptWaypointTests.positions(ctx, "CHEST").isEmpty(); t++) {
            ctx.waitTicks(1);
        }
        List<BlockPos> chests = SimCryptWaypointTests.positions(ctx, "CHEST");
        if (chests.isEmpty()) {
            throw new AssertionError("no chest waypoint in Chambers - nothing to click");
        }
        BlockPos chest = chests.get(0);

        click(ctx, chest);
        expect(ctx, chest, false, "after the click");
        say(ctx, "<Bob> That chest is locked!");
        expect(ctx, chest, false, "after a player's copy of the line");
        say(ctx, "§cThat chest is locked!");
        expect(ctx, chest, true, "after Hypixel's locked line");

        // Opened this time: no line, so it stays gone, also when the line comes long after the click.
        click(ctx, chest);
        ctx.waitTicks(40);
        say(ctx, "§cThat chest is locked!");
        expect(ctx, chest, false, "a locked line 2 s after the click");
        System.out.println("[" + NAME + "] PASS: chest waypoint at " + chest.toShortString()
                + " came back on the locked line only");
    }

    private static void click(ClientGameTestContext ctx, BlockPos chest) {
        ctx.runOnClient(mc -> net.fabricmc.fabric.api.event.player.UseBlockCallback.EVENT.invoker().interact(mc.player,
                mc.level, net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.phys.BlockHitResult(
                        net.minecraft.world.phys.Vec3.atCenterOf(chest), net.minecraft.core.Direction.UP, chest, false)));
    }

    private static void say(ClientGameTestContext ctx, String line) {
        ctx.runOnClient(mc -> mc.getSingleplayerServer().execute(() -> mc.getSingleplayerServer().getPlayerList()
                .broadcastSystemMessage(net.minecraft.network.chat.Component.literal(line), false)));
        ctx.waitTicks(10);
    }

    private static void expect(ClientGameTestContext ctx, BlockPos chest, boolean shown, String when) {
        ctx.waitTicks(5);
        if (SimCryptWaypointTests.positions(ctx, "CHEST").contains(chest) != shown) {
            throw new AssertionError("chest waypoint " + chest.toShortString() + " should be " + (shown ? "drawn" : "gone")
                    + " " + when);
        }
    }
}
