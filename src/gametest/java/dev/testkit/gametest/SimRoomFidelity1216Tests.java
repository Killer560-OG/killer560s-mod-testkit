package dev.testkit.gametest;

import dev.testkit.compat.McCompat;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 1216-sim-room-fidelity (simhunt-1216): every room the sim pastes reads back as its own capture (SimBuildAudit at
 * least 70%). His 26.3 logs showed "Entrance ... match its capture only 62%" on every full floor (5 of 5, any
 * rotation) and Raccoon at 63%; this draws both with Temple and a plain room in one row.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimRoomFidelity1216Tests implements FabricClientGameTest {

    private static final String NAME = "1216-sim-room-fidelity";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";
    private static final String BUILD_AUDIT = "com.killer560.hub.roomsim.SimBuildAudit";
    private static final int ROOM_GRID = 6;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class},
                new Object[]{"gametest"}));
        String failure = null;
        try {
            failure = body(ctx);
        } catch (Throwable t) {
            failure = "scenario threw: " + t;
            t.printStackTrace(System.out);
        } finally {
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
        if (failure != null) {
            throw new AssertionError(failure);
        }
        System.out.println("[" + NAME + "] PASS");
    }

    private static String body(ClientGameTestContext ctx) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> {
            Map<Integer, String> drawn = new LinkedHashMap<>();
            drawn.put(ROOM_GRID * 2 + 1, "Entrance");
            drawn.put(ROOM_GRID * 2 + 2, "Raccoon");
            drawn.put(ROOM_GRID * 2 + 3, "Temple");
            drawn.put(ROOM_GRID * 2 + 4, "Andesite");
            ModUnderTest.staticCall(FLOOR_GEN, "buildExplicit", new Class<?>[]{Minecraft.class, Map.class},
                    new Object[]{mc, drawn});
        }));
        ctx.waitFor(mc -> mc.level != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitTicks(40);
        int wrong = (Integer) ModUnderTest.staticCall(BUILD_AUDIT, "lastBelowThreshold");
        @SuppressWarnings("unchecked")
        List<String> scores = (List<String>) ModUnderTest.staticCall(BUILD_AUDIT, "lastScores");
        System.out.println("[" + NAME + "] room fidelity: " + scores + ", below 70: " + wrong);
        if (scores.size() < 4) {
            return "the audit scored " + scores.size() + " room(s), want the 4 drawn: " + scores;
        }
        if (wrong != 0) {
            return wrong + " room(s) do not read back as their capture: " + scores;
        }
        // Control: the audit must still catch a wrong room. Score Raccoon's capture against Andesite's cell.
        java.util.concurrent.atomic.AtomicBoolean done = new java.util.concurrent.atomic.AtomicBoolean();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                Object raccoon = ModUnderTest.staticCall(ROOM_LIBRARY, "get", new Class<?>[]{String.class},
                        new Object[]{"Raccoon"});
                ModUnderTest.staticCall(BUILD_AUDIT, "record", new Class<?>[]{raccoon.getClass(), int.class, int.class,
                        int.class}, new Object[]{raccoon, 8, 4, 0});
                ModUnderTest.staticCall(BUILD_AUDIT, "verify", new Class<?>[]{net.minecraft.server.level.ServerLevel.class},
                        new Object[]{server.overworld()});
                done.set(true);
            });
        });
        ctx.waitFor(mc -> done.get(), 200);
        @SuppressWarnings("unchecked")
        List<String> withControl = (List<String>) ModUnderTest.staticCall(BUILD_AUDIT, "lastScores");
        String control = withControl.get(withControl.size() - 1);
        System.out.println("[" + NAME + "] control (Raccoon read at Andesite's cell): " + control);
        int controlPct = Integer.parseInt(control.substring(control.indexOf('=') + 1));
        if (!control.startsWith("Raccoon=") || controlPct >= 70) {
            return "the audit passes a wrong room: " + control + " (all " + withControl + ")";
        }
        return null;
    }
}
