package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/** 1205-sim-mw-oneuse-noblink: see {@link SimAcWarpLost1121Tests#ONE_USE} (its sim flight set-up is shared). */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimMwOneUse1205Tests implements FabricClientGameTest {

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (!System.getProperty("testkit.scenario", "").isBlank()) {
            SimAcWarpLost1121Tests.runCase(ctx, SimAcWarpLost1121Tests.ONE_USE);
        }
    }
}
