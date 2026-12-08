package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * <b>1204-sim-insta-passthrough</b> (mod sim-insta-passthrough-1127, found by instapick-fix-1127): the sim cleared an armed
 * room on ANY first teleport in, so a trip that only hops through it (lands, is gone a tick later) insta cleared it; Hypixel's
 * flips came 150-900 ms after the landing (insta-clear.json). A generated F7: room X is armed as a key room, he is teleported
 * into X and out again one tick later (X must stay uncleared and unentered), then teleported in and left standing (X must be
 * insta cleared by that teleport, its key lost): the second half proves the rule still fires, so the first is not vacuous.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimInstaPassthroughTests implements FabricClientGameTest {

    private static final String NAME = "1204-sim-insta-passthrough";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final String SIM_KEY_ROOM = "com.killer560.hub.roomsim.SimKeyRoom";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || !Scenario.named(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class},
                new Object[]{"gametest"}));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                new Object[]{false}));
        List<String> failures = new ArrayList<>();
        try {
            check(ctx, failures);
        } catch (Throwable t) {
            failures.add("threw " + t);
            t.printStackTrace(System.out);
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_KEY_ROOM, "disarm"));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                    new Object[]{true}));
            ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "leave"));
            ctx.runOnClient(mc -> mc.execute(() -> {
                if (mc.level != null) {
                    mc.level.disconnect(net.minecraft.network.chat.Component.literal("scenario over"));
                    mc.disconnectWithSavingScreen();
                }
            }));
            ctx.waitFor(mc -> mc.level == null && mc.getSingleplayerServer() == null);
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> mc.execute(() ->
                    McCompat.setScreen(mc, new net.minecraft.client.gui.screens.TitleScreen())));
            ctx.waitFor(mc -> McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.TitleScreen);
        }
        boolean pass = failures.isEmpty();
        String detail = pass ? "acted as asserted" : String.join("; ", failures);
        System.out.println("[" + NAME + "] " + (pass ? "PASS" : "FAIL") + " - " + detail);
        Report.caseStarted(NAME);
        Report.caseFinished(NAME, pass ? "PASS" : "FAIL", "n/a (singleplayer)", detail, List.of(), List.of());
        SuiteVerdict.finished(NAME);
        if (!pass) {
            throw new AssertionError(detail);
        }
    }

    private static void check(ClientGameTestContext ctx, List<String> failures) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> {
            Object floor = ModUnderTest.enumValue(FLOOR_GEN + "$Floor", "F7");
            ModUnderTest.staticCall(FLOOR_GEN, "generate",
                    new Class<?>[]{Minecraft.class, floor.getClass(), int.class, int.class},
                    new Object[]{mc, floor, 3, 4});
        }));
        ctx.waitFor(mc -> mc.level != null);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitTicks(80);
        SimAutoClearTests.awaitFloorChunks(ctx);
        List<SimAutoClearTests.Room> rooms = SimAutoClearTests.floor(ctx);
        SimAutoClearTests.Room x = rooms.stream().filter(SimAutoClearTests.Room::mob).findFirst().orElse(null);
        SimAutoClearTests.Room away = x == null ? null : rooms.stream()
                .filter(r -> !r.name().equals(x.name()) && Math.hypot(r.x() - x.x(), r.z() - x.z()) > 40).findFirst().orElse(null);
        if (x == null || away == null) {
            failures.add("the premise failed (no mob room with a room 40+ blocks off in " + rooms.size() + " rooms)");
            return;
        }
        int y = ctx.computeOnClient(mc -> ((BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter",
                new Class<?>[]{int.class}, new Object[]{0})).getY()) + 1;
        tp(ctx, away, y);
        ctx.waitTicks(10);
        boolean armed = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(SIM_KEY_ROOM, "armForTest",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, x.name()}));
        if (!armed) {
            failures.add("the premise failed (" + x.name() + " would not arm)");
            return;
        }
        ctx.waitTicks(5);
        tp(ctx, x, y);
        ctx.waitTicks(1);
        tp(ctx, away, y);
        ctx.waitTicks(15);
        String hop = state(ctx);
        System.out.println("[" + NAME + "] after the hop through " + x.name() + ": " + hop);
        String[] st = hop == null ? new String[0] : hop.split("\\|");
        if (st.length < 5 || st[3].equals("true")) {
            failures.add("a hop through " + x.name() + " (in and out within a tick or two) insta cleared it: " + hop);
        }
        tp(ctx, x, y);
        ctx.waitTicks(12);
        String stay = state(ctx);
        System.out.println("[" + NAME + "] after a stay in " + x.name() + ": " + stay);
        String[] s2 = stay == null ? new String[0] : stay.split("\\|");
        if (s2.length < 5 || !s2[3].equals("true") || !"teleport".equals(s2[2])) {
            failures.add("a teleport that stayed in " + x.name() + " did not insta clear it: " + stay);
        }
    }

    private static String state(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall(SIM_KEY_ROOM, "testState"));
    }

    private static void tp(ClientGameTestContext ctx, SimAutoClearTests.Room r, int y) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID me = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(me);
                if (sp != null) {
                    sp.teleportTo(server.overworld(), r.x() + 0.5, y, r.z() + 0.5,
                            java.util.Set.of(net.minecraft.world.entity.Relative.Y_ROT,
                                    net.minecraft.world.entity.Relative.X_ROT), 0f, 0f, false);
                }
            });
        });
    }
}
