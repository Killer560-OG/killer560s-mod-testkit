package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * Leave Rooms Early spends all of a Water Board lever wait (puzzletime-1230: a real clear stood through waits of 53 and 44 ticks with
 * two uncleared rooms next door, each cleared in under a second right after). Same floor, run and checks as
 * 1129-sim-leavewaits-water ({@link SimLeaveWaits1129Tests}): he leaves in a wait, kills in it, is back, and every lever goes on its tick.
 * <ul>
 *   <li>1230-sim-watergap-more: after a room there is time for another one, and he goes on to it before the board. FAILS on a jar
 *   that goes back after one room, or that pads the second one's price past the time left.</li>
 * </ul>
 */
public class SimWaterGaps1230Tests implements FabricClientGameTest {
    private static final String MORE = "1230-sim-watergap-more";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(MORE)) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(MORE, "Dungeons Autopilot is cheat build only");
            return;
        }
        SimLeaveWaits1129Tests.one(ctx, MORE, 1, "123", true);
    }
}
