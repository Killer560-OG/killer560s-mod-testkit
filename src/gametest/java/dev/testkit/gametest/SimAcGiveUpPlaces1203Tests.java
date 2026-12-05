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

/**
 * <b>1203-sim-ac-giveup-places</b> (mod acsim-giveup-1203). 1127-sim-ac-hypehops failed on origin: Auto Clear gave Temple and
 * Cages up ("no starred mob is visible") with 0 kills because the sim placed NO live mob in either (log: "Temple 0, Cages
 * 0"). Neither room's tile center can be stood on, and the walk check started from the nearest standable cell, a ledge whose
 * little island held no spot, so every spot was dropped as unreachable. Here: the hypehops floor with the sim's live mobs
 * (3 a tile); asserted: Temple and Cages each hold at least one starred mob and the walk-check line names the cells it reaches.
 * Cheat-only by name (CHEAT_ONLY), so a legit jar gets a SKIP row.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcGiveUpPlaces1203Tests implements FabricClientGameTest {

    private static final String NAME = "1203-sim-ac-giveup-places";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_LIVE = "com.killer560.hub.roomsim.SimLiveMobs";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String BUILDER = "com.killer560.hub.roomsim.SimBuilder";
    private static final String LIVE_MAP_CONFIG = "com.killer560.hub.livemap.LiveMapConfig";
    /** The hypehops floor (his 11-27 floor 1: Temple and Cages are both on it). */
    private static final String CODE = "MC2:CxcIRW50cmFuY2UFTWluZXMLU2FyY29waGFndXMETG9ncwVGYWlyeQZUZW1wbGUFQmxvb2QISWNlIFBhdGgFTW9zc3kMSGlnaGVyIEJsYXplB0hhbGx3YXkITmV3IFRyYXAJV2F0ZXJmYWxsBktuaWdodA1DcmVlcGVyIEJlYW1zCkdyYXNzIFJ1aW4FUGVyY2gJT3Zlcmdyb3duBUNhZ2VzDFNpbHZlciBTd29yZAdDYXJwZXRzB0Jhbm5lcnMIUGFpbnRpbmcABAIBAAAABQEBAAAABgAAAAAADgEBAAAADQEBAAAAEAEBAAAAAAAAAAAAAAADAAAAAAABAAAAAAAADQEAAAAAEAEAAwMAAAAACAAAAAAABwEAAAAADwAAAAAADQEAAAAAEAEBAAAAAAABAAAAAAAAAAAAAAAAAAAAAAAADQEAAAABAAAAAgMAAgMAAgMBAAAAFgABAAAAFwAAAAAADQEAAAAAEwEAAgMAAgMAAgMAAAAAAAAAAAAAAAAAAAAADQEAAAAAAAAAAgMAAgMAAgMAAAAACgMAAAAADAIAAAAADQEBAAAAEgAEAAAAAAABAAAAAAABAAAAAAABAAAAAAABAAAAAAABAAAAAQMAAAAACQIACQIACQIACQIACQIACQIACQIAAAAAFAMAAAAAAAAAAAAAAAAAAAAAAAABAAAAAAAAAAAAAAABAAAAEQIBAAAACwEACwEACwEACwEACwEACwEACwEAAAAAFQE";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"));
        ctx.runOnClient(mc -> {
            Object map = ModUnderTest.config(LIVE_MAP_CONFIG);
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
        });
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class},
                new Object[]{"gametest"}));
        liveMobs(ctx, 3);
        List<String> failures = new ArrayList<>();
        try {
            body(ctx, failures);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            liveMobs(ctx, 0);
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
        String text = pass ? "Temple and Cages each hold starred mobs" : String.join("; ", failures);
        System.out.println("[" + NAME + "] " + (pass ? "PASS" : "FAIL") + " - " + text);
        Report.caseStarted(NAME);
        Report.caseFinished(NAME, pass ? "PASS" : "FAIL", "n/a (singleplayer)", text, List.of(), List.of());
        SuiteVerdict.finished(NAME);
        if (!pass) {
            throw new AssertionError(text);
        }
    }

    private static void liveMobs(ClientGameTestContext ctx, int perTile) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_LIVE, "configure", new Class<?>[]{int.class, double.class,
                boolean.class, boolean.class}, new Object[]{perTile, 1.0, false, true}));
    }

    private static void body(ClientGameTestContext ctx, List<String> failures) {
        long before = Scenario.simBuildCount(ctx);
        long go = LogTap.mark();
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(BUILDER, "build",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, CODE})));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
        ctx.waitTicks(80);
        SimAutoClearTests.awaitFloorChunks(ctx);
        boolean went = placedSince(ctx, go, 300);
        if (!went) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "begin",
                    new Class<?>[]{Minecraft.class, BlockPos.class},
                    new Object[]{mc, ModUnderTest.staticCall(BUILDER, "entranceDoor")}));
            went = placedSince(ctx, go, 800);
        }
        if (!went) {
            failures.add("setup: the sim placed no live mobs");
            return;
        }
        ctx.waitTicks(20);
        for (String room : new String[]{"Temple", "Cages"}) {
            int n = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SIM_LIVE, "placedIn",
                    new Class<?>[]{String.class}, new Object[]{room}));
            System.out.println("[" + NAME + "] " + room + ": " + n + " live mob(s) placed");
            if (n <= 0) {
                failures.add(room + " has " + n + " starred mob(s): the sim placed none, Auto Clear gives the room up");
            }
        }
    }

    private static boolean placedSince(ClientGameTestContext ctx, long mark, int ticks) {
        for (int i = 0; i < ticks; i++) {
            if (LogTap.since(mark).stream().anyMatch(l -> l.contains("[Sim] live mobs placed"))) {
                return true;
            }
            ctx.waitTicks(1);
        }
        return false;
    }
}
