package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * <b>1216-sim-ac-noaotv</b> (mod ac2-lows-1216, audit-ac2-1216.md #7): 1127-sim-ac-giveup-sealed's floor with no Aspect of
 * the Void in his bags. Auto Clear may say "Could not find ASPECT_OF_THE_VOID" at most once per 5 s; origin said it on
 * every tick a warp was primed.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcNoAotv1216Tests implements FabricClientGameTest {

    @Override
    public void runTest(ClientGameTestContext ctx) {
        SimAcGiveUp1127Tests.run(ctx, "1216-sim-ac-noaotv", true);
    }
}
