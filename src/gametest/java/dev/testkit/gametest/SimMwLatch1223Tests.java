package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/** 1223-sim-mw-latch-keep, -world, -mana: see {@link SimAcWarpLost1121Tests#KEEP} (its sim flight set-up is shared). */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimMwLatch1223Tests implements FabricClientGameTest {

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank()) {
            return;
        }
        AssertionError first = null;
        for (String name : new String[]{SimAcWarpLost1121Tests.KEEP, SimAcWarpLost1121Tests.WORLD, SimAcWarpLost1121Tests.MANA}) {
            try {
                SimAcWarpLost1121Tests.runCase(ctx, name);
            } catch (AssertionError e) {
                first = first == null ? e : first;
            }
        }
        if (first != null) {
            throw first;
        }
    }
}
