package dev.testkit.gametest;

import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;

/**
 * 1231-sim-ac-tomb-cold (Supertall): {@link SimAcTombNoWay1229Tests} with the floor graph made cold right before the clear, so
 * the trip's search runs out of time. That miss proves nothing: the trip waits for the graph instead of trying two more
 * stands, and the tomb is left for later, never struck off.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcTombCold1231Tests implements FabricClientGameTest {

    private static final String NAME = "1231-sim-ac-tomb-cold";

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
                SimMapWarmingTests.coldTrip(ctx);
                List<String> log = SimAutoClearTomb1223Tests.clear(ctx, "Supertall", failures);
                long trips = log.stream().filter(l -> l.contains("[AutoClear] Prince: etherwarp to ")).count();
                boolean tried = log.stream().anyMatch(l -> l.contains("[AutoClear] Prince:") && l.contains("- opening it ("));
                if (!tried || trips < 1) {
                    failures.add("the case did not act: tomb wanted " + tried + ", " + trips + " trip(s) to it");
                }
                boolean cold = log.stream().anyMatch(l -> l.contains("while the floor is still being mapped")
                        || l.contains("while the floor graph is still warming up"));
                if (!cold) {
                    failures.add("no trip met the cold graph - nothing was tested");
                }
                if (log.stream().anyMatch(l -> l.contains("[AutoClear] Prince: no etherwarp spot reached"))) {
                    failures.add("the tomb was struck off on misses of a cold graph");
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
            ctx.runOnClient(mc -> SimMapWarmingTests.field("com.killer560.hub.livemap.autoclear.ClearExecutor", "testColdMiss", false));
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
