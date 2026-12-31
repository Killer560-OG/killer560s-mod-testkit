package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * <b>1231-sim-acsceptre-slowbat</b> (mod slowline-others-1231): on a 600 ms line a sceptre bat shows about 15 ticks after its
 * cast. The good phase of {@code 1127-sim-acsceptre-seenbat}: no trusted cast is taken back and cast again for want of its bat.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcSlowBat1231Tests implements FabricClientGameTest {

    private static final String NAME = "1231-sim-acsceptre-slowbat";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        SimAcSceptreSeenBat1127Tests.run(ctx, NAME, 600);
    }
}
