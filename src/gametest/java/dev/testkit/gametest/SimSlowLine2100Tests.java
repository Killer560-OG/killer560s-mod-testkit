package dev.testkit.gametest;

import dev.testkit.harness.SimSeed;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * <b>1231-sim-map-long-slow-line</b>: the 1230 map trips at {@value #SLOW_MS} ms a round trip, where a long trip has more
 * warps than go out before the first answer. Each still goes a tick after the last: the trip takes one round trip more than
 * on a fast line, not two. The floor is held, for one with a trip of {@value #LONG_TRIP}+ warps.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimSlowLine2100Tests implements FabricClientGameTest {

    private static final String NAME = "1231-sim-map-long-slow-line";
    private static final int SLOW_MS = 2100;
    private static final int LONG_TRIP = 26;
    private static final long FLOOR = 1138318523638011512L;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank()) {
            return;
        }
        SimSeed.replay("*=" + FLOOR);
        SimAcWarpLost1121Tests.runCase(ctx, NAME, (c, f) -> SimSlowLine1230Tests.trips(c, f, NAME, SLOW_MS, LONG_TRIP));
    }
}
