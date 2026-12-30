package dev.testkit.gametest;

import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;

/**
 * 1229-sim-ac-tomb-noway (Supertall): the prince's tomb sits high up where no warp from the floor reaches. The trips to it
 * fail; the room is cleared all the same and never given up, and only one failed trip is paid for.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcTombNoWay1229Tests implements FabricClientGameTest {

    private static final String NAME = "1229-sim-ac-tomb-noway";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(NAME, "Auto Clear is cheat build only");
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
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
        });
        List<String> failures = new ArrayList<>();
        String did = "";
        try {
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimState", "enter",
                    new Class<?>[]{String.class}, new Object[]{"gametest"}));
            SimAutoClearTomb1223Tests.clearOnEntry(ctx, false);
            if (SimAutoClearTomb1223Tests.enter(ctx, "Supertall", failures)) {
                List<String> log = SimAutoClearTomb1223Tests.clear(ctx, "Supertall", failures);
                long trips = log.stream().filter(l -> l.contains("[AutoClear] Prince: etherwarp to ")).count();
                boolean tried = log.stream().anyMatch(l -> l.contains("[AutoClear] Prince:") && l.contains("- opening it ("));
                if (!tried || trips < 1) {
                    failures.add("the case did not act: tomb wanted " + tried + ", " + trips + " trip(s) to it");
                }
                if (trips > 1) {
                    failures.add(trips + " trips to a tomb no warp reaches, 1 allowed");
                }
                did = "tomb wanted " + tried + ", " + trips + " trip(s) to it";
            }
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            failures.add("threw: " + t);
        } finally {
            SimAutoClearTomb1223Tests.clearOnEntry(ctx, true);
            SimMobFloorTests.leave(ctx);
        }
        String detail = (failures.isEmpty() ? "" : String.join("; ", failures) + " | ") + did;
        String verdict = failures.isEmpty() ? "PASS" : "FAIL";
        System.out.println("[" + NAME + "] " + verdict + " - " + detail);
        Report.caseStarted(NAME);
        Report.caseFinished(NAME, verdict, "n/a (singleplayer)", detail, List.of(), List.of());
        SuiteVerdict.finished(NAME);
        if (!failures.isEmpty()) {
            throw new AssertionError(detail);
        }
    }
}
