package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * 1230-fairy-guide-replan: the guide starts where the island is joined and orders the souls from there. Auto Fairy Souls
 * started somewhere else must plan again from where he stands: beside soul 3 it takes soul 3 first, at once.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class FairyReplanTests implements FabricClientGameTest {

    @Override
    public void runTest(ClientGameTestContext ctx) {
        String name = "1230-fairy-guide-replan";
        if (!Mod.isCheat()) {
            if (!Scenario.skip(name)) {
                Scenario.skipped(name, "Auto Fairy Souls is cheat build only");
            }
            return;
        }
        Scenario.run(ctx, name, (server, scenario) -> TestMap.on(server).survival().build(), (server, scenario) -> {
            FairyIslandTests.startOverride = "63.2,186.0,3.0,0,0";
            FairyIslandTests.stopAfterSouls = 1;
            FairyIslandTests.Outcome o;
            try {
                o = FairyIslandTests.runIsland(ctx, server, scenario, "BAYOU_SPILL", FairyIslandTests.meta("BAYOU_SPILL"), 100, 300);
            } finally {
                FairyIslandTests.startOverride = null;
                FairyIslandTests.stopAfterSouls = Integer.MAX_VALUE;
            }
            scenario.log(o.line());
            double[] head = FairyIslandTests.guideHeadAtStart;
            if (head == null || Math.hypot(head[0] - 62.5, head[2] - 5.5) < 4) {
                throw new AssertionError(name + ": no guide from the join spot leading elsewhere - the run proves nothing");
            }
            if (!o.collectedAt.containsKey(3)) {
                throw new AssertionError(name + ": he stands beside soul 3 and did not collect it first - the guide was "
                        + "leading to " + java.util.Arrays.toString(head) + ", collected " + o.collectedAt.keySet());
            }
        });
    }
}
