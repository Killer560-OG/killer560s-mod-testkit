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
 * A walk into a key room and a warp that reach the server in one tick: he entered on foot, so nothing is insta cleared
 * and its key is not lost. The sim saw only where the tick ended and called it a teleport.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimKeyRoomWalkWarp1229Tests implements FabricClientGameTest {

    private static final String NAME = "1229-sim-keyroom-walkwarp";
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
        FloorChunks.await(ctx);
        List<SimAutoClearTests.Room> rooms = SimAutoClearTests.floor(ctx);
        SimAutoClearTests.Room x = rooms.stream().filter(SimAutoClearTests.Room::mob).findFirst().orElse(null);
        if (x == null) {
            failures.add("the premise failed (no mob room in " + rooms.size() + " rooms)");
            return;
        }
        int y = ctx.computeOnClient(mc -> ((BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter",
                new Class<?>[]{int.class}, new Object[]{0})).getY()) + 1;
        // the tile's box is 15 blocks each way from its center: half a block outside its west side
        tp(ctx, new SimAutoClearTests.Room(x.name(), x.x() - 16, x.z(), x.mob()), y);
        ctx.waitTicks(10);
        boolean armed = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(SIM_KEY_ROOM, "armForTest",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, x.name()}));
        ctx.waitTicks(5);
        String start = state(ctx);
        if (!armed || start == null || !"false".equals(start.split("\\|")[1])) {
            failures.add("the premise failed (" + x.name() + " armed " + armed + ", state " + start + ")");
            return;
        }
        // one server task, so one server tick: a walked step over the edge, then the sim's own warp further in
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID me = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(me);
                sp.setPos(x.x() - 14.5, sp.getY(), sp.getZ());
                ModUnderTest.staticCall("com.killer560.hub.roomsim.SimAbilities", "teleport",
                        new Class<?>[]{sp.getClass(), double.class, double.class, double.class},
                        new Object[]{sp, x.x() + 0.5, sp.getY(), x.z() + 0.5});
            });
        });
        ctx.waitTicks(12);
        String after = state(ctx);
        System.out.println("[" + NAME + "] after a walk and a warp in one tick into " + x.name() + ": " + after);
        String[] st = after == null ? new String[0] : after.split("\\|");
        if (st.length < 5 || !"walk".equals(st[2]) || !"false".equals(st[3])) {
            failures.add("walked in and warped in one tick, " + x.name() + " was not entered on foot: " + after);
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
