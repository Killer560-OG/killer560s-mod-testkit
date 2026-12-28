package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * {@code 1228-sim-rushfloor-start}: his Dragon floor ({@link RushFloors1223#DRAGON}) starts in the Entrance at doorway
 * height, not in the cavity under it (the sim stood him at y -49, so the floor could not be benched).
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimRushFloorStart1228Tests implements FabricClientGameTest {
    private static final String CASE = "1228-sim-rushfloor-start";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(CASE)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(CASE, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> Mod.staticCall("roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) Mod.staticCall("roomsim.RoomLibrary", "isReady"), 2400);
        List<String> bad = new ArrayList<>();
        String detail = "";
        String codeBefore = System.getProperty("testkit.mobfloorCode", "");
        try {
            System.setProperty("testkit.mobfloorCode", ctx.computeOnClient(mc -> RushFloors1223.code(RushFloors1223.DRAGON, Map.of())));
            List<String> built = new ArrayList<>();
            SimMobFloorTests.buildMobFloor(ctx, built, new ArrayList<>());
            ctx.waitTicks(40);
            double[] at = ctx.computeOnClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
            int off = ctx.computeOnClient(mc -> (Integer) Mod.staticCall("roomsim.SimAltitude", "offset"));
            BlockPos mid = ctx.computeOnClient(mc -> (BlockPos) Mod.staticCall("livemap.DungeonLayout", "cellCenter", 6, 0));
            detail = "stood at " + at[0] + " " + at[1] + " " + at[2] + ", entrance tile centre " + mid.toShortString()
                    + ", floor offset " + off;
            if (Math.abs(at[0] - mid.getX()) > 16 || Math.abs(at[2] - mid.getZ()) > 16) {
                bad.add("not in the Entrance's tile");
            }
            if (at[1] - off < 64) {
                bad.add("under the Entrance: captured height " + (at[1] - off) + ", its doorways are at 64 or over");
            }
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            bad.add("threw: " + t);
        } finally {
            SimMobFloorTests.leave(ctx);
            ctx.runOnClient(mc -> Mod.staticCall("roomsim.SimMobFloor", "setEnabled", false));
            if (codeBefore.isBlank()) {
                System.clearProperty("testkit.mobfloorCode");
            } else {
                System.setProperty("testkit.mobfloorCode", codeBefore);
            }
        }
        String all = detail + (bad.isEmpty() ? "" : " | FAILED: " + String.join("; ", bad));
        System.out.println("[" + CASE + "] " + (bad.isEmpty() ? "PASS" : "FAIL") + " - " + all);
        Report.caseStarted(CASE);
        Report.caseFinished(CASE, bad.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)", all, List.of(), List.of());
        SuiteVerdict.finished(CASE);
        if (!bad.isEmpty()) {
            throw new AssertionError(String.join("; ", bad));
        }
    }
}
