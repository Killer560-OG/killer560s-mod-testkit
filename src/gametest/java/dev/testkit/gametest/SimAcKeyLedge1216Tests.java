package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * <b>1216-sim-ac-keyledge</b> (mod ac2-keyroomtick-1216, audit-ac2-1216.md #2): 1020-sim-ac-keyroom's floor, but he starts
 * on a 10-high pillar 6 blocks from the key room's way-in door, where no walk goes in. Auto Clear must go by the door's
 * near-side stand and walk in from there; origin counted the failed foot plan as a try every tick and gave the key room
 * up (or stopped the run) 4 ticks in.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcKeyLedge1216Tests implements FabricClientGameTest {

    @Override
    public void runTest(ClientGameTestContext ctx) {
        SimKeyRoomTests.run(ctx, "1216-sim-ac-keyledge", true);
    }
}
